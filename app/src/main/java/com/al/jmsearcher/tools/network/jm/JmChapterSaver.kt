package com.al.jmsearcher.tools.network.jm

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** 一次章节保存的结果。 */
data class JmSaveResult(
    val count: Int,
    val directory: String,
    val isPublic: Boolean,
)

/**
 * 把章节图片保存到相册。
 *
 * - Android 10+：通过 MediaStore 写入 `Pictures/JM/...`，无需存储权限；
 * - Android 9 及以下：有存储权限时写入公共图片目录，否则退回到应用私有目录。
 *
 * 重复保存同一章节时会覆盖同名文件，而不是不断产生副本。
 */
internal class JmChapterSaver(private val context: Context) {

    suspend fun save(
        chapter: JmChapterDetail,
        api: JmQueryApi,
        onProgress: suspend (done: Int, total: Int) -> Unit,
    ): JmSaveResult = withContext(Dispatchers.IO) {
        val total = chapter.pages.size
        val directoryName = buildDirectoryName(chapter)
        val public = canWritePublicPictures()
        val scannedFiles = mutableListOf<String>()

        onProgress(0, total)
        chapter.pages.forEachIndexed { index, page ->
            val raw = api.fetchImage(chapter.photoId, page.fileName)
            val image = withContext(Dispatchers.Default) {
                JmImageDecoder.toSaveable(raw, page.segments, page.fileName)
            }
            val fileName = "%04d.%s".format(page.index, image.extension)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                writeToMediaStore(directoryName, fileName, image)
            } else {
                val file = writeToFileSystem(directoryName, fileName, image, public)
                if (public) scannedFiles += file.absolutePath
            }
            onProgress(index + 1, total)
        }

        if (scannedFiles.isNotEmpty()) {
            MediaScannerConnection.scanFile(context, scannedFiles.toTypedArray(), null, null)
        }

        JmSaveResult(
            count = total,
            directory = if (public) {
                "图片/JM/$directoryName"
            } else {
                "应用私有目录/Pictures/JM/$directoryName"
            },
            isPublic = public,
        )
    }

    private fun buildDirectoryName(chapter: JmChapterDetail): String {
        val safeName = chapter.name
            .replace(INVALID_FILE_CHARS, "_")
            .trim()
            .take(40)
            .trimEnd('.', ' ')
            .ifEmpty { "chapter" }
        return "JM${chapter.photoId}_$safeName"
    }

    private fun canWritePublicPictures(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun writeToMediaStore(
        directoryName: String,
        fileName: String,
        image: JmSaveableImage,
    ) {
        val resolver = context.contentResolver
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val relativePath = "${Environment.DIRECTORY_PICTURES}/$ROOT_DIR/$directoryName"

        // 同名文件已存在时复用原条目，实现覆盖保存。
        val existingId = resolver.query(
            collection,
            arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.RELATIVE_PATH),
            "${MediaStore.Images.Media.DISPLAY_NAME} = ?",
            arrayOf(fileName),
            null,
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val pathColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)
            while (cursor.moveToNext()) {
                val path = cursor.getString(pathColumn)?.trimEnd('/').orEmpty()
                if (path == relativePath) return@use cursor.getLong(idColumn)
            }
            null
        }

        val uri = if (existingId != null) {
            ContentUris.withAppendedId(collection, existingId)
        } else {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, image.mimeType)
                put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            resolver.insert(collection, values) ?: throw IOException("无法创建相册文件")
        }

        resolver.openOutputStream(uri, "wt")?.use { it.write(image.bytes) }
            ?: throw IOException("无法写入相册文件")

        // 覆盖已有图片或发布新图片，都确保条目对相册可见。
        val values = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
        resolver.update(uri, values, null, null)
    }

    @Suppress("DEPRECATION")
    private fun writeToFileSystem(
        directoryName: String,
        fileName: String,
        image: JmSaveableImage,
        public: Boolean,
    ): File {
        val base = if (public) {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        } else {
            context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir
        }
        val directory = File(File(base, ROOT_DIR), directoryName)
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("无法创建保存目录")
        }
        return File(directory, fileName).apply { writeBytes(image.bytes) }
    }

    companion object {
        private const val ROOT_DIR = "JM"
        private val INVALID_FILE_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
    }
}