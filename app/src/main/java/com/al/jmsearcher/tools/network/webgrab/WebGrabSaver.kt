package com.al.jmsearcher.tools.network.webgrab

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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 把抓取结果保存到公共目录：
 * - 正文 → Downloads/ToolBox 抓取/ 下的 txt 文件
 * - 图片 → Pictures/ToolBox 抓取/<页面标题>/
 *
 * Android 10+ 走 MediaStore，无需存储权限；Android 9 及以下需要
 * WRITE_EXTERNAL_STORAGE，由界面在保存前申请。
 */
internal class WebGrabSaver(private val context: Context) {

    suspend fun saveText(page: GrabPage): String = withContext(Dispatchers.IO) {
        if (page.text.isBlank()) throw IOException("没有可保存的正文")
        val bytes = buildTextDocument(page)
        val baseName = sanitizeFileName(page.title.ifBlank { "webpage" }, 50)
            .ifBlank { "webpage" }
        val fileName = "$baseName.txt"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveTextToDownloads(bytes, fileName)
        } else {
            saveTextToFileSystem(bytes, fileName)
        }
    }

    suspend fun saveImage(image: DownloadedImage, page: GrabPage): String =
        withContext(Dispatchers.IO) {
            val directoryName = sanitizeFileName(page.title.ifBlank { "webpage" }, 40)
                .ifBlank { "webpage" }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveImageToMediaStore(image, directoryName)
            } else {
                saveImageToFileSystem(image, directoryName)
            }
        }

    internal fun buildTextDocument(page: GrabPage): ByteArray {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        val header = buildString {
            appendLine(page.title.ifBlank { "未命名页面" })
            appendLine(page.url)
            appendLine("抓取时间：$time")
            appendLine("=".repeat(40))
            appendLine()
        }
        return (header + page.text).toByteArray(Charsets.UTF_8)
    }

    private fun saveTextToDownloads(bytes: ByteArray, fileName: String): String {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$GRAB_ROOT_DIRECTORY/"
        val displayName = uniqueMediaName(collection, relativePath, fileName)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: throw IOException("无法创建下载文件")
        try {
            resolver.openOutputStream(uri, "w")?.use { it.write(bytes) }
                ?: throw IOException("无法写入下载文件")
        } catch (error: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
        resolver.update(
            uri,
            ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
            null,
            null,
        )
        return "下载/$GRAB_ROOT_DIRECTORY/$displayName"
    }

    @Suppress("DEPRECATION")
    private fun saveTextToFileSystem(bytes: ByteArray, fileName: String): String {
        requireWritePermission()
        val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val directory = File(base, GRAB_ROOT_DIRECTORY)
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("无法创建下载目录")
        }
        val file = uniqueFile(directory, fileName)
        FileOutputStream(file).use { it.write(bytes) }
        MediaScannerConnection.scanFile(
            context,
            arrayOf(file.absolutePath),
            arrayOf("text/plain"),
            null,
        )
        return "下载/$GRAB_ROOT_DIRECTORY/${file.name}"
    }

    private fun saveImageToMediaStore(image: DownloadedImage, directoryName: String): String {
        val resolver = context.contentResolver
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val relativePath =
            "${Environment.DIRECTORY_PICTURES}/$GRAB_ROOT_DIRECTORY/$directoryName/"
        val displayName = uniqueMediaName(collection, relativePath, image.fileName)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, image.mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: throw IOException("无法创建相册文件")
        try {
            resolver.openOutputStream(uri, "w")?.use { it.write(image.bytes) }
                ?: throw IOException("无法写入相册文件")
        } catch (error: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
        resolver.update(
            uri,
            ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
            null,
            null,
        )
        return "图片/$GRAB_ROOT_DIRECTORY/$directoryName/$displayName"
    }

    @Suppress("DEPRECATION")
    private fun saveImageToFileSystem(image: DownloadedImage, directoryName: String): String {
        requireWritePermission()
        val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val directory = File(File(base, GRAB_ROOT_DIRECTORY), directoryName)
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("无法创建相册目录")
        }
        val file = uniqueFile(directory, image.fileName)
        FileOutputStream(file).use { it.write(image.bytes) }
        MediaScannerConnection.scanFile(
            context,
            arrayOf(file.absolutePath),
            arrayOf(image.mimeType),
            null,
        )
        return "图片/$GRAB_ROOT_DIRECTORY/$directoryName/${file.name}"
    }

    private fun requireWritePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            throw IOException("需要存储权限才能保存到公共目录")
        }
    }

    private fun uniqueMediaName(
        collection: Uri,
        relativePath: String,
        requested: String,
    ): String {
        var index = 0
        while (true) {
            val candidate = if (index == 0) requested else withSuffix(requested, index)
            if (!mediaNameExists(collection, relativePath, candidate)) return candidate
            index++
        }
    }

    private fun mediaNameExists(
        collection: Uri,
        relativePath: String,
        displayName: String,
    ): Boolean {
        val normalizedPath = relativePath.trimEnd('/')
        return context.contentResolver.query(
            collection,
            arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.RELATIVE_PATH),
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
            arrayOf(displayName),
            null,
        )?.use { cursor ->
            val pathColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
            while (cursor.moveToNext()) {
                if (cursor.getString(pathColumn)?.trimEnd('/') == normalizedPath) {
                    return@use true
                }
            }
            false
        } ?: false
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
        return if (dot <= 0) {
            "$name($index)"
        } else {
            name.substring(0, dot) + "($index)" + name.substring(dot)
        }
    }
}