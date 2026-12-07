package com.al.jmsearcher.tools.image.exif

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.IOException
import java.util.Locale

internal data class ExifRow(val label: String, val value: String)

internal data class ExifSection(val title: String, val rows: List<ExifRow>)

internal data class ExifInfo(
    val width: Int,
    val height: Int,
    val sections: List<ExifSection>,
    val latitude: Double?,
    val longitude: Double?,
    val altitudeMeters: Double?,
    val hasExif: Boolean,
    val orientation: Int,
) {
    val hasLocation: Boolean get() = latitude != null && longitude != null

    val hasRotation: Boolean get() = orientation in 2..8
}

/** 读取图片的 EXIF 信息，整理成分组字段供界面展示。 */
internal fun readExifInfo(context: Context, uri: Uri): ExifInfo {
    val parsed = try {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).let(::parseExif)
        }
    } catch (exception: IOException) {
        null
    } catch (exception: RuntimeException) {
        // 部分第三方 Provider 返回的流不可寻址，按「没有可读 EXIF」处理。
        null
    }

    val bounds = readImageBounds(context, uri)
    val width = parsed?.width?.takeIf { it > 0 } ?: bounds.first
    val height = parsed?.height?.takeIf { it > 0 } ?: bounds.second
    if (parsed == null) {
        val imageRows = buildList {
            if (width > 0 && height > 0) {
                add(ExifRow("尺寸", "$width × $height"))
            }
        }
        return ExifInfo(
            width = width,
            height = height,
            sections = if (imageRows.isEmpty()) emptyList() else listOf(ExifSection("图像", imageRows)),
            latitude = null,
            longitude = null,
            altitudeMeters = null,
            hasExif = false,
            orientation = ExifInterface.ORIENTATION_NORMAL,
        )
    }

    val sections = buildList {
        val imageRows = buildList {
            if (width > 0 && height > 0) add(ExifRow("尺寸", "$width × $height"))
            if (parsed.orientation != ExifInterface.ORIENTATION_NORMAL) {
                add(ExifRow("方向", orientationLabel(parsed.orientation)))
            }
        }
        if (imageRows.isNotEmpty()) add(ExifSection("图像", imageRows))

        val cameraRows = buildList {
            combineCamera(parsed.make, parsed.model)?.let { add(ExifRow("相机", it)) }
            parsed.lens?.let { add(ExifRow("镜头", it)) }
            parsed.software?.let { add(ExifRow("软件", it)) }
        }
        if (cameraRows.isNotEmpty()) add(ExifSection("相机与镜头", cameraRows))

        val shootingRows = buildList {
            formatDateTime(parsed.dateTimeOriginal ?: parsed.dateTime, parsed.offsetTime ?: parsed.offsetTimeOriginal)
                ?.let { add(ExifRow("拍摄时间", it)) }
            formatExposureTime(parsed.exposureTime)?.let { add(ExifRow("曝光时间", it)) }
            formatAperture(parsed.fNumber)?.let { add(ExifRow("光圈", it)) }
            parsed.iso?.let { add(ExifRow("ISO", it.toString())) }
            formatFocalLength(parsed.focalLength)?.let { add(ExifRow("焦距", it)) }
            parsed.focalLength35mm?.let { add(ExifRow("等效焦距", "${it}mm")) }
            flashLabel(parsed.flash)?.let { add(ExifRow("闪光灯", it)) }
            whiteBalanceLabel(parsed.whiteBalance)?.let { add(ExifRow("白平衡", it)) }
        }
        if (shootingRows.isNotEmpty()) add(ExifSection("拍摄参数", shootingRows))

        val authorRows = buildList {
            parsed.artist?.let { add(ExifRow("作者", it)) }
            parsed.copyright?.let { add(ExifRow("版权", it)) }
        }
        if (authorRows.isNotEmpty()) add(ExifSection("作者与版权", authorRows))

        val locationRows = buildList {
            if (parsed.latitude != null && parsed.longitude != null) {
                add(ExifRow("纬度", formatLatitude(parsed.latitude)))
                add(ExifRow("经度", formatLongitude(parsed.longitude)))
            }
            parsed.altitude?.let {
                add(ExifRow("海拔", String.format(Locale.ROOT, "%.1f 米", it)))
            }
            gpsDateTime(parsed.gpsDateStamp, parsed.gpsTimeStamp)?.let { add(ExifRow("定位时间", it)) }
            parsed.gpsMethod?.let { add(ExifRow("定位方式", it)) }
        }
        if (locationRows.isNotEmpty()) add(ExifSection("位置信息", locationRows))
    }

    return ExifInfo(
        width = width,
        height = height,
        sections = sections,
        latitude = parsed.latitude,
        longitude = parsed.longitude,
        altitudeMeters = parsed.altitude,
        hasExif = parsed.hasExif,
        orientation = parsed.orientation,
    )
}

private data class ParsedExif(
    val width: Int,
    val height: Int,
    val make: String?,
    val model: String?,
    val lens: String?,
    val software: String?,
    val artist: String?,
    val copyright: String?,
    val dateTime: String?,
    val dateTimeOriginal: String?,
    val offsetTime: String?,
    val offsetTimeOriginal: String?,
    val exposureTime: Double,
    val fNumber: Double,
    val iso: Int?,
    val focalLength: Double,
    val focalLength35mm: Int?,
    val flash: Int,
    val whiteBalance: Int,
    val orientation: Int,
    val latitude: Double?,
    val longitude: Double?,
    val altitude: Double?,
    val gpsDateStamp: String?,
    val gpsTimeStamp: String?,
    val gpsMethod: String?,
    val hasExif: Boolean,
)

private fun parseExif(exif: ExifInterface): ParsedExif {
    val latLong: DoubleArray =
        runCatching { exif.getLatLong() }.getOrNull() ?: DoubleArray(0)
    val latitude = latLong.getOrNull(0)?.takeIf { it.isFinite() && it in -90.0..90.0 }
    val longitude = latLong.getOrNull(1)?.takeIf { it.isFinite() && it in -180.0..180.0 }

    val altitude = exif.getAttributeDouble(ExifInterface.TAG_GPS_ALTITUDE, Double.NaN)
        .takeIf { it.isFinite() }
        ?.let { if (exif.getAttributeInt(ExifInterface.TAG_GPS_ALTITUDE_REF, 0) == 1) -it else it }

    return ParsedExif(
        width = exif.getAttributeInt(ExifInterface.TAG_PIXEL_X_DIMENSION, 0)
            .takeIf { it > 0 }
            ?: exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0),
        height = exif.getAttributeInt(ExifInterface.TAG_PIXEL_Y_DIMENSION, 0)
            .takeIf { it > 0 }
            ?: exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0),
        make = exif.cleanAttribute(ExifInterface.TAG_MAKE),
        model = exif.cleanAttribute(ExifInterface.TAG_MODEL),
        lens = exif.cleanAttribute(ExifInterface.TAG_LENS_MODEL)
            ?: exif.cleanAttribute(ExifInterface.TAG_LENS_MAKE),
        software = exif.cleanAttribute(ExifInterface.TAG_SOFTWARE),
        artist = exif.cleanAttribute(ExifInterface.TAG_ARTIST),
        copyright = exif.cleanAttribute(ExifInterface.TAG_COPYRIGHT),
        dateTime = exif.cleanAttribute(ExifInterface.TAG_DATETIME),
        dateTimeOriginal = exif.cleanAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
        offsetTime = exif.cleanAttribute(ExifInterface.TAG_OFFSET_TIME),
        offsetTimeOriginal = exif.cleanAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
        exposureTime = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0),
        fNumber = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0),
        iso = exif.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, -1)
            .takeIf { it > 0 },
        focalLength = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0),
        focalLength35mm = exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, -1)
            .takeIf { it > 0 },
        flash = exif.getAttributeInt(ExifInterface.TAG_FLASH, -1),
        whiteBalance = exif.getAttributeInt(ExifInterface.TAG_WHITE_BALANCE, -1),
        orientation = exif.getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        ).takeIf { it in 2..8 } ?: ExifInterface.ORIENTATION_NORMAL,
        latitude = latitude,
        longitude = longitude,
        altitude = altitude,
        gpsDateStamp = exif.cleanAttribute(ExifInterface.TAG_GPS_DATESTAMP),
        gpsTimeStamp = exif.cleanAttribute(ExifInterface.TAG_GPS_TIMESTAMP),
        gpsMethod = exif.cleanAttribute(ExifInterface.TAG_GPS_PROCESSING_METHOD),
        hasExif = runCatching { exif.hasAnyMetadata() }.getOrDefault(false),
    )
}

/**
 * ExifInterface 1.3.x 没有 `hasAttributes()`，用常见标签判断是否真的存在 EXIF。
 *
 * 注意不能使用方向、图像宽高等标签：`ExifInterface` 解析结束时会无条件补上
 * 默认值（方向 0、宽高 0、光源 0），即使文件里根本没有 EXIF 也会让
 * `hasAttribute` 返回 true，从而把干净副本误判成仍有元数据。
 */
internal fun ExifInterface.hasAnyMetadata(): Boolean =
    EXIF_METADATA_TAGS.any { hasAttribute(it) }

private val EXIF_METADATA_TAGS = listOf(
    ExifInterface.TAG_MAKE,
    ExifInterface.TAG_MODEL,
    ExifInterface.TAG_DATETIME,
    ExifInterface.TAG_DATETIME_ORIGINAL,
    ExifInterface.TAG_EXPOSURE_TIME,
    ExifInterface.TAG_F_NUMBER,
    ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
    ExifInterface.TAG_FOCAL_LENGTH,
    ExifInterface.TAG_LENS_MODEL,
    ExifInterface.TAG_SOFTWARE,
    ExifInterface.TAG_ARTIST,
    ExifInterface.TAG_COPYRIGHT,
    ExifInterface.TAG_IMAGE_DESCRIPTION,
    ExifInterface.TAG_USER_COMMENT,
    ExifInterface.TAG_GPS_LATITUDE,
    ExifInterface.TAG_GPS_LONGITUDE,
    ExifInterface.TAG_GPS_ALTITUDE,
)

private fun ExifInterface.cleanAttribute(tag: String): String? =
    getAttribute(tag)
        ?.filter { !it.isISOControl() }
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

private fun readImageBounds(context: Context, uri: Uri): Pair<Int, Int> {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    return try {
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
        options.outWidth.coerceAtLeast(0) to options.outHeight.coerceAtLeast(0)
    } catch (exception: IOException) {
        0 to 0
    } catch (exception: RuntimeException) {
        0 to 0
    }
}

private fun combineCamera(make: String?, model: String?): String? {
    val cleanMake = make.orEmpty().trim()
    val cleanModel = model.orEmpty().trim()
    return when {
        cleanModel.isEmpty() -> cleanMake.takeIf { it.isNotEmpty() }
        cleanMake.isEmpty() -> cleanModel
        cleanModel.startsWith(cleanMake, ignoreCase = true) -> cleanModel
        else -> "$cleanMake $cleanModel"
    }
}

private fun formatDateTime(raw: String?, offset: String?): String? {
    val trimmed = raw.orEmpty().trim()
    if (trimmed.isEmpty()) return null
    val normalized = if (trimmed.length >= 19 && trimmed[4] == ':' && trimmed[7] == ':') {
        buildString {
            append(trimmed, 0, 4).append('-')
            append(trimmed, 5, 7).append('-')
            append(trimmed, 8, 10)
            append(trimmed, 10, trimmed.length)
        }
    } else {
        trimmed
    }
    return if (offset.isNullOrBlank()) normalized else "$normalized（UTC$offset）"
}

private fun gpsDateTime(dateStamp: String?, timeStamp: String?): String? {
    val date = dateStamp.orEmpty().trim().replace(':', '-').takeIf { it.isNotEmpty() }
    val time = timeStamp.orEmpty().trim().takeIf { it.isNotEmpty() }
    return when {
        date != null && time != null -> "$date $time UTC"
        date != null -> "$date UTC"
        else -> null
    }
}

private fun orientationLabel(orientation: Int): String = when (orientation) {
    ExifInterface.ORIENTATION_ROTATE_90 -> "旋转 90°"
    ExifInterface.ORIENTATION_ROTATE_180 -> "旋转 180°"
    ExifInterface.ORIENTATION_ROTATE_270 -> "旋转 270°"
    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> "水平翻转"
    ExifInterface.ORIENTATION_FLIP_VERTICAL -> "垂直翻转"
    ExifInterface.ORIENTATION_TRANSPOSE -> "转置"
    ExifInterface.ORIENTATION_TRANSVERSE -> "反向转置"
    else -> "正常"
}

private fun flashLabel(flash: Int): String? = when (flash) {
    -1 -> null
    0x00 -> "未闪光"
    0x01 -> "闪光"
    0x05 -> "闪光（未检测到反射光）"
    0x07 -> "闪光（检测到反射光）"
    0x08 -> "未闪光（强制）"
    0x09 -> "闪光（强制）"
    0x10 -> "未闪光（自动）"
    0x18 -> "未闪光（自动，强制关闭）"
    0x19 -> "闪光（自动）"
    else -> if (flash and 0x01 == 1) "闪光" else "未闪光"
}

private fun whiteBalanceLabel(whiteBalance: Int): String? = when (whiteBalance) {
    0 -> "自动"
    1 -> "手动"
    else -> null
}