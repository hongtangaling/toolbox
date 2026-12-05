package com.al.jmsearcher.tools.image

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat

/** 相册列表里的一张图片；uri 可直接交给 Coil 和 ImageDecoder。 */
internal data class GalleryImage(
    val uri: String,
    val name: String,
    val size: Long,
    val dateAdded: Long,
)

/** 一次最多读取的图片数量，避免相册特别大时查询过久。 */
internal const val GALLERY_IMAGE_LIMIT = 500

/**
 * 是否已经能读取相册。
 *
 * Android 14 起允许用户只授权「部分照片」，此时 READ_MEDIA_IMAGES 会被拒绝，
 * 但 READ_MEDIA_VISUAL_USER_SELECTED 已授权，MediaStore 只返回用户选中的那部分。
 */
internal fun hasGalleryPermission(context: Context): Boolean = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
        isGranted(context, Manifest.permission.READ_MEDIA_IMAGES) ||
            isGranted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)

    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
        isGranted(context, Manifest.permission.READ_MEDIA_IMAGES)

    else -> isGranted(context, Manifest.permission.READ_EXTERNAL_STORAGE)
}

/** 当前是否需要按系统版本申请对应权限。 */
internal fun galleryPermissionRequest(): Array<String> = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )

    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
        arrayOf(Manifest.permission.READ_MEDIA_IMAGES)

    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

/** 已授权但只是部分照片（Android 14+）。 */
internal fun hasPartialGalleryAccess(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        !isGranted(context, Manifest.permission.READ_MEDIA_IMAGES) &&
        isGranted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)

/**
 * 按添加时间从新到旧读取相册图片元数据。
 *
 * 只查元数据、不读像素；调用方应在 IO 线程执行。无权限时会返回空列表。
 */
internal fun loadGalleryImages(
    context: Context,
    limit: Int = GALLERY_IMAGE_LIMIT,
): List<GalleryImage> {
    val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    } else {
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    }
    val projection = arrayOf(
        MediaStore.Images.Media._ID,
        MediaStore.Images.Media.DISPLAY_NAME,
        MediaStore.Images.Media.SIZE,
        MediaStore.Images.Media.DATE_ADDED,
    )
    val images = ArrayList<GalleryImage>()
    runCatching {
        context.contentResolver.query(
            collection,
            projection,
            null,
            null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC",
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
            val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            while (cursor.moveToNext() && images.size < limit) {
                val uri = ContentUris.withAppendedId(collection, cursor.getLong(idColumn))
                images += GalleryImage(
                    uri = uri.toString(),
                    name = cursor.getString(nameColumn) ?: "image",
                    size = if (cursor.isNull(sizeColumn)) -1L else cursor.getLong(sizeColumn),
                    dateAdded = cursor.getLong(dateColumn),
                )
            }
        }
    }
    return images
}

private fun isGranted(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED