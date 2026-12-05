package com.al.jmsearcher.tools.image

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import kotlin.math.roundToInt

/** 压缩参数：JPEG 质量与长边上限（null 表示不缩放）。 */
internal data class ImageCompressOptions(
    val quality: Int,
    val maxLongSide: Int?,
)

internal class CompressedImage(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
)

internal sealed interface CompressOutcome {
    data class Success(
        val compressed: CompressedImage,
        val savedPath: String,
    ) : CompressOutcome

    data class Failure(val message: String) : CompressOutcome
}

/**
 * 读取相册图片、按长边缩放、重新编码为 JPEG，并保存到相册。
 *
 * 必须在 IO 线程调用；返回值区分“压缩失败”和“保存失败”，便于界面逐张展示。
 */
internal fun compressAndSaveImage(
    context: Context,
    uri: Uri,
    originalName: String,
    options: ImageCompressOptions,
): CompressOutcome = try {
    val compressed = compressImage(context, uri, options)
    val path = saveToGallery(context, compressedFileName(originalName), compressed.bytes)
    CompressOutcome.Success(compressed, path)
} catch (error: OutOfMemoryError) {
    CompressOutcome.Failure("图片太大，内存不足")
} catch (error: Exception) {
    if (error is CancellationException) throw error
    CompressOutcome.Failure(error.message ?: "压缩失败")
}

/** 只做压缩不落盘，测试或预览时可复用。 */
internal fun compressImage(
    context: Context,
    uri: Uri,
    options: ImageCompressOptions,
): CompressedImage {
    val quality = options.quality.coerceIn(10, 100)
    val bitmap = decodeScaledBitmap(context, uri, options.maxLongSide)
    try {
        val source = if (bitmap.hasAlpha()) flattenOnWhite(bitmap) else bitmap
        try {
            val output = ByteArrayOutputStream()
            if (!source.compress(Bitmap.CompressFormat.JPEG, quality, output)) {
                throw IOException("JPEG 编码失败")
            }
            return CompressedImage(
                bytes = output.toByteArray(),
                width = bitmap.width,
                height = bitmap.height,
            )
        } finally {
            if (source !== bitmap) source.recycle()
        }
    } finally {
        bitmap.recycle()
    }
}

/**
 * 按长边限制计算缩放后的尺寸，保持宽高比；尺寸非法时返回 0。
 *
 * 这个函数不依赖 Android，便于单元测试。
 */
internal fun fittedSize(width: Int, height: Int, maxLongSide: Int?): Pair<Int, Int> {
    if (width <= 0 || height <= 0) return 0 to 0
    if (maxLongSide == null || maxLongSide <= 0) return width to height
    val longSide = maxOf(width, height)
    if (longSide <= maxLongSide) return width to height
    val scale = maxLongSide.toDouble() / longSide
    return (width * scale).roundToInt().coerceAtLeast(1) to
        (height * scale).roundToInt().coerceAtLeast(1)
}

/** 人类可读的字节数，固定使用 1024 进制与一位小数。 */
internal fun formatByteSize(bytes: Long): String {
    if (bytes < 0) return "未知"
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.ROOT, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.ROOT, "%.1f MB", mb)
    return String.format(Locale.ROOT, "%.2f GB", mb / 1024.0)
}

/** 由原文件名生成压缩后的文件名，去掉路径分隔符等非法字符。 */
internal fun compressedFileName(originalName: String): String {
    val rawBase = originalName.substringBeforeLast('.', originalName)
    val base = buildString {
        for (ch in rawBase) {
            append(if (ch in "\\/:*?\"<>|" || ch.isISOControl()) '_' else ch)
        }
    }.trim().take(MAX_BASE_NAME_LENGTH).ifBlank { "image" }
    return "${base}_compressed.jpg"
}

private fun decodeScaledBitmap(context: Context, uri: Uri, maxLongSide: Int?): Bitmap {
    val resolver = context.contentResolver
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val source = ImageDecoder.createSource(resolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val target = fittedSize(info.size.width, info.size.height, maxLongSide)
            if (target.first != info.size.width || target.second != info.size.height) {
                decoder.setTargetSize(target.first, target.second)
            }
            // 软件位图才能安全 compress/recycle；ImageDecoder 默认会应用 EXIF 旋转。
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = false
        }
    }

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("无法读取图片尺寸")
    val decodeOptions = BitmapFactory.Options().apply {
        inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxLongSide)
    }
    val decoded = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, decodeOptions)
    } ?: throw IOException("无法解码图片")
    if (maxLongSide == null) return decoded
    val (width, height) = fittedSize(decoded.width, decoded.height, maxLongSide)
    if (width == decoded.width && height == decoded.height) return decoded
    val scaled = Bitmap.createScaledBitmap(decoded, width, height, true)
    if (scaled !== decoded) decoded.recycle()
    return scaled
}

/** 计算 2 的幂采样，让解码后的长边尽量接近但不超过限制。 */
private fun sampleSizeFor(width: Int, height: Int, maxLongSide: Int?): Int {
    if (maxLongSide == null || maxLongSide <= 0) return 1
    var sample = 1
    while (maxOf(width, height) / (sample * 2) >= maxLongSide) sample *= 2
    return sample
}

private fun flattenOnWhite(bitmap: Bitmap): Bitmap {
    val output = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
    Canvas(output).apply {
        drawColor(Color.WHITE)
        drawBitmap(bitmap, 0f, 0f, null)
    }
    return output
}

private fun saveToGallery(context: Context, fileName: String, bytes: ByteArray): String {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val resolver = context.contentResolver
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_PICTURES}/$ROOT_DIRECTORY/"
        val displayName = uniqueMediaName(context, relativePath, fileName)
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("无法创建相册文件")
        try {
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: throw IOException("无法写入相册文件")
        } catch (error: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
        val publish = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
        resolver.update(uri, publish, null, null)
        return "图片/$ROOT_DIRECTORY/$displayName"
    }

    if (ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) != PackageManager.PERMISSION_GRANTED
    ) {
        throw IOException("需要存储权限才能保存到相册")
    }
    val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
    val directory = File(base, ROOT_DIRECTORY)
    if (!directory.exists() && !directory.mkdirs()) {
        throw IOException("无法创建保存目录")
    }
    val file = uniqueFile(directory, fileName)
    FileOutputStream(file).use { it.write(bytes) }
    MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/jpeg"), null)
    return "图片/$ROOT_DIRECTORY/${file.name}"
}

/** 在相册目标目录里查重；同名时追加 (1)、(2)…，避免覆盖已有文件。 */
private fun fileNameExists(context: Context, relativePath: String, fileName: String): Boolean {
    val resolver = context.contentResolver
    return resolver.query(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.RELATIVE_PATH),
        "${MediaStore.Images.Media.DISPLAY_NAME} = ?",
        arrayOf(fileName),
        null,
    )?.use { cursor ->
        val pathColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)
        while (cursor.moveToNext()) {
            val path = cursor.getString(pathColumn)?.trimEnd('/')
            if (path == relativePath.trimEnd('/')) return@use true
        }
        false
    } ?: false
}

private fun uniqueMediaName(context: Context, relativePath: String, requested: String): String {
    var index = 0
    while (true) {
        val candidate = if (index == 0) requested else withSuffix(requested, index)
        if (!fileNameExists(context, relativePath, candidate)) return candidate
        index++
    }
}

private fun withSuffix(name: String, index: Int): String {
    val dot = name.lastIndexOf('.')
    return if (dot <= 0) {
        "$name($index)"
    } else {
        name.substring(0, dot) + "($index)" + name.substring(dot)
    }
}

private fun uniqueFile(directory: File, requested: String): File {
    var index = 0
    while (true) {
        val candidate = if (index == 0) requested else withSuffix(requested, index)
        val file = File(directory, candidate)
        if (!file.exists()) return file
        index++
    }
}

internal const val IMAGE_COMPRESS_MAX_ITEMS = 12

private const val ROOT_DIRECTORY = "ToolBox 压缩"
private const val MAX_BASE_NAME_LENGTH = 60