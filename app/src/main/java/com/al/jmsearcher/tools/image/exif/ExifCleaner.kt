package com.al.jmsearcher.tools.image.exif

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

internal data class SelectedImageMeta(
    val displayName: String,
    val sizeBytes: Long,
    val mimeType: String,
)

internal data class CleanedImage(
    val savedPath: String,
    val savedUri: Uri?,
    val fileName: String,
    val sourceSizeBytes: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val formatLabel: String,
    val reencoded: Boolean,
    val verifiedClean: Boolean,
    val notes: List<String>,
)

internal sealed interface CleanOutcome {
    data class Success(val cleaned: CleanedImage) : CleanOutcome
    data class Failure(val message: String) : CleanOutcome
}

/**
 * 读取图片展示名、体积与 MIME 类型。
 *
 * 部分 Provider 不返回体积或 MIME，此时分别用 -1 和空字符串表示。
 */
internal fun queryImageMeta(context: Context, uri: Uri): SelectedImageMeta {
    var displayName = "image"
    var sizeBytes = -1L
    try {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0) {
                    cursor.getString(nameIndex)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                }
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    sizeBytes = cursor.getLong(sizeIndex)
                }
            }
        }
    } catch (exception: RuntimeException) {
        // Provider 查询失败时保留默认值，后续按未知体积展示。
    }
    return SelectedImageMeta(
        displayName = displayName,
        sizeBytes = sizeBytes,
        mimeType = context.contentResolver.getType(uri).orEmpty(),
    )
}

/**
 * 生成一份去除元数据的副本并保存到相册，原图完全不动。
 *
 * JPEG / PNG / WebP 且方向正常时按容器无损剥离；带旋转标记的图片和 HEIC
 * 无法只删元数据（方向信息就在元数据里），因此重新编码为 JPEG。
 *
 * 必须在 IO 线程调用。
 */
internal fun cleanAndSave(context: Context, uri: Uri, meta: SelectedImageMeta): CleanOutcome = try {
    val format = detectUriFormat(context, uri)
    if (format == ImageFormat.UNKNOWN) {
        throw IOException("暂不支持这种图片格式，请选择 JPEG、PNG、WebP 或 HEIC/HEIF 图片")
    }
    if (format == ImageFormat.HEIC && Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
        throw IOException("当前系统版本无法解码 HEIC/HEIF，请在 Android 9 及以上使用")
    }

    val orientation = readOrientation(context, uri)
    val workDir = File(context.cacheDir, "exif-clean-${System.nanoTime()}")
    if (!workDir.mkdirs()) throw IOException("无法创建临时目录")

    try {
        val notes = mutableListOf<String>()
        val mustReencode = format == ImageFormat.HEIC || orientation in 2..8
        val outputFile: File
        val formatLabel: String
        val extension: String
        val mimeType: String
        var width: Int
        var height: Int
        var reencoded = false

        if (mustReencode) {
            outputFile = File(workDir, "clean.jpg")
            val dimensions = reencodeToJpeg(context, uri, orientation, outputFile)
            width = dimensions.first
            height = dimensions.second
            reencoded = true
            formatLabel = ImageFormat.JPEG.label
            extension = ImageFormat.JPEG.extension
            mimeType = ImageFormat.JPEG.mimeType
            if (format == ImageFormat.HEIC) {
                notes += "HEIC/HEIF 无法只删除元数据，已转换为 JPEG（质量 95）。"
            }
            if (format != ImageFormat.HEIC && orientation in 2..8) {
                notes += "原图带旋转标记，已重新编码为 JPEG 以保留正确方向。"
            }
            notes += "重新编码后画质会有轻微损失。"
        } else {
            val sourceFile = File(workDir, "source.${format.extension}")
            copyUriToFile(context, uri, sourceFile)
            outputFile = File(workDir, "clean.${format.extension}")
            when (format) {
                ImageFormat.JPEG -> FileInputStream(sourceFile).use { input ->
                    FileOutputStream(outputFile).use { output -> stripJpegMetadata(input, output) }
                }

                ImageFormat.PNG -> FileInputStream(sourceFile).use { input ->
                    FileOutputStream(outputFile).use { output -> stripPngMetadata(input, output) }
                }

                ImageFormat.WEBP -> stripWebpMetadata(sourceFile, outputFile)

                else -> throw IOException("暂不支持这种图片格式")
            }
            val dimensions = readFileBounds(outputFile)
            width = dimensions.first
            height = dimensions.second
            formatLabel = format.label
            extension = format.extension
            mimeType = format.mimeType
            notes += "已无损移除 EXIF（含 GPS）、XMP 与 IPTC 等元数据，像素数据未重新编码。"
        }

        val verified = verifyNoMetadata(outputFile)
        val requestedName = cleanedFileName(meta.displayName, extension)
        val saved = saveToGallery(context, outputFile, requestedName, mimeType)

        CleanOutcome.Success(
            CleanedImage(
                savedPath = saved.displayPath,
                savedUri = saved.uri,
                fileName = saved.displayName,
                sourceSizeBytes = meta.sizeBytes,
                sizeBytes = outputFile.length(),
                width = width,
                height = height,
                formatLabel = formatLabel,
                reencoded = reencoded,
                verifiedClean = verified,
                notes = notes,
            ),
        )
    } finally {
        workDir.deleteRecursively()
    }
} catch (error: OutOfMemoryError) {
    CleanOutcome.Failure("图片太大，内存不足")
} catch (error: Exception) {
    if (error is CancellationException) throw error
    CleanOutcome.Failure(error.message ?: "清除元数据失败")
}

private fun detectUriFormat(context: Context, uri: Uri): ImageFormat = try {
    context.contentResolver.openInputStream(uri)?.use { detectImageFormat(readHeader(it)) }
        ?: ImageFormat.UNKNOWN
} catch (exception: IOException) {
    ImageFormat.UNKNOWN
}

private fun readOrientation(context: Context, uri: Uri): Int = try {
    context.contentResolver.openInputStream(uri)?.use { stream ->
        ExifInterface(stream).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    }.takeIf { it != null && it in 2..8 } ?: ExifInterface.ORIENTATION_NORMAL
} catch (exception: IOException) {
    ExifInterface.ORIENTATION_NORMAL
} catch (exception: RuntimeException) {
    ExifInterface.ORIENTATION_NORMAL
}

private fun reencodeToJpeg(
    context: Context,
    uri: Uri,
    orientation: Int,
    outputFile: File,
): Pair<Int, Int> {
    val decoded = decodeBitmap(context, uri)
    // Android 9+ 的 ImageDecoder 会自动应用 EXIF 方向；旧系统需要手动旋转。
    val oriented = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
        applyOrientation(decoded, orientation)
    } else {
        decoded
    }
    if (oriented !== decoded) decoded.recycle()

    val flattened = flattenAlphaIfNeeded(oriented)
    if (flattened !== oriented) oriented.recycle()

    try {
        FileOutputStream(outputFile).use { output ->
            if (!flattened.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)) {
                throw IOException("JPEG 编码失败")
            }
        }
        return flattened.width to flattened.height
    } finally {
        flattened.recycle()
    }
}

@Suppress("DEPRECATION")
private fun decodeBitmap(context: Context, uri: Uri): Bitmap {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }
    val options = BitmapFactory.Options().apply {
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, options)
    } ?: throw IOException("无法读取图片")
}

private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
    if (orientation == ExifInterface.ORIENTATION_NORMAL) return bitmap
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.setRotate(90f)
            matrix.postScale(-1f, 1f)
        }

        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.setRotate(-90f)
            matrix.postScale(-1f, 1f)
        }

        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        else -> return bitmap
    }
    return try {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    } catch (error: IllegalArgumentException) {
        bitmap
    }
}

private fun flattenAlphaIfNeeded(bitmap: Bitmap): Bitmap {
    if (!bitmap.hasAlpha()) return bitmap
    val flattened = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
    Canvas(flattened).apply {
        drawColor(Color.WHITE)
        drawBitmap(bitmap, 0f, 0f, null)
    }
    return flattened
}

private fun copyUriToFile(context: Context, uri: Uri, destination: File) {
    context.contentResolver.openInputStream(uri)?.use { input ->
        FileOutputStream(destination).use { output -> copyStream(input, output) }
    } ?: throw IOException("无法读取图片")
}

private fun readFileBounds(file: File): Pair<Int, Int> {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    FileInputStream(file).use { BitmapFactory.decodeStream(it, null, options) }
    return options.outWidth.coerceAtLeast(0) to options.outHeight.coerceAtLeast(0)
}

private fun verifyNoMetadata(file: File): Boolean = try {
    val exif = ExifInterface(file)
    !exif.hasAnyMetadata() &&
        exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE) == null &&
        exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE) == null
} catch (exception: IOException) {
    false
} catch (exception: RuntimeException) {
    false
}

private data class SavedFile(
    val displayPath: String,
    val displayName: String,
    val uri: Uri?,
)

private fun saveToGallery(
    context: Context,
    sourceFile: File,
    requestedName: String,
    mimeType: String,
): SavedFile {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val resolver = context.contentResolver
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_PICTURES}/$ROOT_DIRECTORY/"
        val displayName = uniqueMediaName(context, relativePath, requestedName)
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("无法创建相册文件")
        try {
            resolver.openOutputStream(uri)?.use { output ->
                FileInputStream(sourceFile).use { input -> copyStream(input, output) }
            } ?: throw IOException("无法写入相册文件")
        } catch (error: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
        val publish = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
        resolver.update(uri, publish, null, null)
        return SavedFile(
            displayPath = "图片/$ROOT_DIRECTORY/$displayName",
            displayName = displayName,
            uri = uri,
        )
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
    val file = uniqueFile(directory, requestedName)
    FileInputStream(sourceFile).use { input ->
        FileOutputStream(file).use { output -> copyStream(input, output) }
    }
    MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mimeType), null)
    return SavedFile(
        displayPath = "图片/$ROOT_DIRECTORY/${file.name}",
        displayName = file.name,
        uri = Uri.fromFile(file),
    )
}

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

private fun copyStream(input: InputStream, output: OutputStream) {
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        output.write(buffer, 0, read)
    }
}

private const val ROOT_DIRECTORY = "ToolBox 去元数据"
private const val JPEG_QUALITY = 95