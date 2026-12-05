package com.al.jmsearcher.tools.network.fileshare.p2p

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * 接收文件的落盘位置。
 *
 * Android 10+ 写入「下载/ToolBox P2P」，通过 MediaStore 发布，无需存储权限；
 * Android 9 及以下有存储权限时写入公共下载目录，否则退回应用私有目录。
 */
internal class P2pFileStore(private val context: Context) {

    internal data class Sink(
        val stream: OutputStream,
        val label: String,
        val uri: Uri? = null,
        val file: File? = null,
        val publicFile: Boolean = false,
    )

    fun open(rawName: String, rawMime: String): Sink {
        val name = sanitizeReceivedFileName(rawName)
        val mime = rawMime
            .takeIf { it.isNotBlank() && it.contains('/') }
            ?: "application/octet-stream"
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            openMediaStore(name, mime)
        } else {
            openLegacy(name)
        }
    }

    /** 文件写完并校验通过后调用，让系统媒体库看到它。 */
    fun finish(sink: Sink) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val uri = sink.uri ?: return
            val values = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            runCatching { context.contentResolver.update(uri, values, null, null) }
        } else if (sink.publicFile) {
            sink.file?.let { file ->
                MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
            }
        }
    }

    /** 传输失败或校验不通过时删除半成品。 */
    fun abort(sink: Sink) {
        runCatching { sink.stream.close() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            sink.uri?.let { uri -> runCatching { context.contentResolver.delete(uri, null, null) } }
        } else {
            sink.file?.let { file -> runCatching { file.delete() } }
        }
    }

    private fun openMediaStore(name: String, mime: String): Sink {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "$ROOT_DIRECTORY/"
        val displayName = uniqueMediaName(relativePath, name)
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("无法在下载目录创建文件")
        val stream = resolver.openOutputStream(uri, "w")
            ?: run {
                runCatching { resolver.delete(uri, null, null) }
                throw IOException("无法写入下载目录")
            }
        return Sink(
            stream = stream,
            label = "下载/ToolBox P2P/$displayName",
            uri = uri,
        )
    }

    private fun openLegacy(name: String): Sink {
        val canWritePublic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED
        val base = if (canWritePublic) {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        } else {
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        }
        val directory = File(base, "ToolBox P2P")
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("无法创建下载目录")
        }
        val file = uniqueFile(directory, name)
        return Sink(
            stream = FileOutputStream(file),
            label = if (canWritePublic) {
                "下载/ToolBox P2P/${file.name}"
            } else {
                "应用私有目录/Download/ToolBox P2P/${file.name}"
            },
            file = file,
            publicFile = canWritePublic,
        )
    }

    private fun uniqueMediaName(relativePath: String, requested: String): String {
        val resolver = context.contentResolver
        var index = 0
        while (true) {
            val candidate = if (index == 0) requested else withSuffix(requested, index)
            val exists = resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} = ?",
                arrayOf(candidate, relativePath),
                null,
            )?.use { cursor -> cursor.moveToFirst() } ?: false
            if (!exists) return candidate
            index++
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

    private fun withSuffix(name: String, index: Int): String {
        val dot = name.lastIndexOf('.')
        return if (dot > 0) {
            "${name.substring(0, dot)} ($index)${name.substring(dot)}"
        } else {
            "$name ($index)"
        }
    }

    companion object {
        private val ROOT_DIRECTORY = "${Environment.DIRECTORY_DOWNLOADS}/ToolBox P2P"
        private const val MAX_NAME_LENGTH = 120
        private val INVALID_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

        /** 去掉路径分隔符和控制字符，避免对端用文件名做目录穿越。 */
        internal fun sanitizeReceivedFileName(raw: String): String {
            val base = raw.substringAfterLast('/').substringAfterLast('\\')
            val cleaned = base
                .replace(INVALID_CHARS, "_")
                .trim()
                .trimEnd('.', ' ')
            if (cleaned.isEmpty()) return "received.bin"
            if (cleaned.length <= MAX_NAME_LENGTH) return cleaned

            val dot = cleaned.lastIndexOf('.')
            val extension = if (dot >= 0 && cleaned.length - dot <= 12) {
                cleaned.substring(dot)
            } else {
                ""
            }
            val stem = if (extension.isEmpty()) cleaned else cleaned.substring(0, dot)
            return stem.take((MAX_NAME_LENGTH - extension.length).coerceAtLeast(1)) + extension
        }
    }
}