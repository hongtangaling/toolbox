package com.al.jmsearcher.tools.network.magnet

import org.json.JSONException
import org.json.JSONObject
import java.util.Locale

/** 接口返回的资源类型，未知类型统一落到 [UNKNOWN]。 */
enum class MagnetMediaType(val label: String) {
    UNKNOWN("未知"),
    FOLDER("文件夹"),
    VIDEO("视频"),
    TEXT("文本"),
    IMAGE("图片"),
    AUDIO("音频"),
    ARCHIVE("压缩包"),
    FONT("字体"),
    DOCUMENT("文档"),
    ;

    companion object {
        fun from(raw: String): MagnetMediaType = when (raw.trim().lowercase(Locale.US)) {
            "folder" -> FOLDER
            "video" -> VIDEO
            "text" -> TEXT
            "image" -> IMAGE
            "audio" -> AUDIO
            "archive" -> ARCHIVE
            "font" -> FONT
            "document" -> DOCUMENT
            else -> UNKNOWN
        }
    }
}

/**
 * 一帧预览截图。
 *
 * [seconds] 是截图在原视频中的时间点；文件夹类资源没有时间点，接口返回 0。
 */
data class MagnetScreenshot(
    val seconds: Long,
    val url: String,
)

/** 一条磁力链的解析结果。 */
data class MagnetPreview(
    val name: String,
    val mediaType: MagnetMediaType,
    val sizeBytes: Long,
    val fileCount: Int,
    val screenshots: List<MagnetScreenshot>,
) {
    val sizeLabel: String get() = formatSize(sizeBytes)
}

/** 接口或网络异常，[message] 可直接展示给用户。 */
class MagnetPreviewException(message: String) : Exception(message)

private val supportedLinkPrefixes = listOf("magnet:?", "http://", "https://")

/**
 * 本地预校验，避免明显无效的输入也去请求接口。
 *
 * @return 错误提示；通过校验时返回 null。
 */
fun validatePreviewLink(raw: String): String? {
    val link = raw.trim()
    return when {
        link.isEmpty() -> "请先粘贴磁力链接"
        supportedLinkPrefixes.none { link.startsWith(it, ignoreCase = true) } ->
            "链接需以 magnet:? 或 http(s):// 开头"
        else -> null
    }
}

/**
 * 解析 whatslink.info 的响应。
 *
 * 接口即使业务失败也返回 HTTP 200，错误信息在 `error` 字段里；
 * 对于无法识别的链接，服务端会返回空 name 且 count 为 0。
 */
fun parseMagnetPreview(body: String): MagnetPreview {
    val json = try {
        JSONObject(body)
    } catch (error: JSONException) {
        throw MagnetPreviewException("服务返回的数据格式异常")
    }

    val error = json.optString("error").trim()
    if (error.isNotEmpty()) throw MagnetPreviewException(error)

    val name = json.optString("name").trim()
    val count = json.optInt("count", 0)
    if (name.isEmpty() && count == 0) {
        throw MagnetPreviewException("无法识别该链接，请确认是有效的磁力链")
    }

    val rawType = json.optString("file_type")
        .ifEmpty { json.optString("type") }
    val mediaType = MagnetMediaType.from(rawType)
    val sizeBytes = json.optLong("size", 0L)

    // 无效磁力链（例如全 0 的 info hash）会返回 UNKNOWN + 0 字节 + 名称等于 hash，
    // 这类结果没有展示价值，直接按失败处理。
    if (mediaType == MagnetMediaType.UNKNOWN && sizeBytes <= 0L) {
        throw MagnetPreviewException("未获取到有效资源信息，请确认磁力链是否有效")
    }

    val screenshots = buildList {
        val array = json.optJSONArray("screenshots") ?: return@buildList
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val url = item.optString("screenshot").trim()
            if (url.isEmpty()) continue
            add(MagnetScreenshot(seconds = item.optLong("time", 0L), url = url))
        }
    }

    return MagnetPreview(
        name = name.ifEmpty { "未命名资源" },
        mediaType = mediaType,
        sizeBytes = sizeBytes,
        fileCount = count,
        screenshots = screenshots,
    )
}

/** 字节数转可读大小，例如 276445467 -> "263.6 MB"。 */
fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return "未知"
    if (bytes < 1024L) return "$bytes B"

    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes / 1024.0
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < units.lastIndex) {
        value /= 1024.0
        unitIndex++
    }
    return String.format(Locale.US, "%.1f %s", value, units[unitIndex])
}

/** 秒数转 mm:ss（超过一小时为 h:mm:ss）。 */
fun formatScreenshotTime(seconds: Long): String {
    val total = seconds.coerceAtLeast(0L)
    val hours = total / 3600
    val minutes = total % 3600 / 60
    val remainder = total % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, remainder)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, remainder)
    }
}