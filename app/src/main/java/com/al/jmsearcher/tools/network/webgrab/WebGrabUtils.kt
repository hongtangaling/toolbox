package com.al.jmsearcher.tools.network.webgrab

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLDecoder
import java.util.Locale

/** 图片的真实格式（由文件头判断，不信任 Content-Type）。 */
internal data class ImageType(
    val mimeType: String,
    val extension: String,
)

/**
 * 校验并补全网页地址。
 *
 * 用户只输入 `example.com/page` 时默认补 `https://`；只接受 http/https。
 */
internal fun parsePageUrl(raw: String): HttpUrl {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) throw GrabException("请输入网页地址")
    if (trimmed.length > 2048) throw GrabException("网址太长")
    val withScheme = if (
        trimmed.startsWith("https://", ignoreCase = true) ||
        trimmed.startsWith("http://", ignoreCase = true)
    ) {
        trimmed
    } else {
        "https://$trimmed"
    }
    val url = withScheme.toHttpUrlOrNull() ?: throw GrabException("网址格式不正确")
    if (url.host.isBlank()) throw GrabException("网址格式不正确")
    return url
}

/** 去掉文件名里的路径分隔符、控制字符和首尾空白。 */
internal fun sanitizeFileName(raw: String, maxLength: Int = 60): String {
    if (maxLength <= 0) return ""
    val cleaned = buildString {
        for (char in raw) {
            append(if (char in INVALID_FILE_CHARS || char.isISOControl()) '_' else char)
        }
    }
    return cleaned
        .trim()
        .trimEnd('.', ' ')
        .take(maxLength)
        .trim()
        .trimEnd('.', ' ')
}

/** MIME 对应的常见扩展名。 */
internal fun extensionForMime(mimeType: String): String = when (mimeType.lowercase(Locale.ROOT)) {
    "image/png" -> "png"
    "image/gif" -> "gif"
    "image/webp" -> "webp"
    "image/bmp" -> "bmp"
    "image/avif" -> "avif"
    else -> "jpg"
}

/**
 * 用文件头识别图片格式。
 *
 * 返回 null 表示不是本工具支持的位图（SVG、ICO 等会被跳过）。
 */
internal fun sniffImage(bytes: ByteArray): ImageType? {
    if (bytes.size < 12) return null
    fun ascii(offset: Int, length: Int): String =
        String(bytes, offset, length, Charsets.US_ASCII)

    return when {
        bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() ->
            ImageType("image/jpeg", "jpg")

        bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() ->
            ImageType("image/png", "png")

        ascii(0, 3) == "GIF" ->
            ImageType("image/gif", "gif")

        ascii(0, 4) == "RIFF" && ascii(8, 4) == "WEBP" ->
            ImageType("image/webp", "webp")

        ascii(0, 2) == "BM" ->
            ImageType("image/bmp", "bmp")

        ascii(4, 4) == "ftyp" && ascii(8, 4) in AVIF_BRANDS ->
            ImageType("image/avif", "avif")

        else -> null
    }
}

/**
 * 从图片 URL 推导保存用的文件名，扩展名以真实格式为准。
 *
 * 很多站点的图片地址末段只是纯数字（例如 `.../0`），这时改用 [hint]
 * （图片 alt 或“页面标题_序号”），避免相册里出现一排 `0.webp`。
 */
internal fun imageFileName(url: HttpUrl, mimeType: String, hint: String? = null): String {
    val segment = url.pathSegments.lastOrNull().orEmpty()
    val decoded = runCatching {
        URLDecoder.decode(segment.replace("+", "%2B"), "UTF-8")
    }.getOrDefault(segment)
    val urlBase = sanitizeFileName(decoded.substringBeforeLast('.', decoded))
    val base = when {
        urlBase.isBlank() -> sanitizeFileName(hint.orEmpty())
        urlBase.all { it.isDigit() } || urlBase.lowercase(Locale.ROOT) in GENERIC_IMAGE_NAMES ->
            sanitizeFileName(hint.orEmpty()).ifBlank { urlBase }
        else -> urlBase
    }
    return "${base.ifBlank { "image" }}.${extensionForMime(mimeType)}"
}

/** 人类可读的字节数。 */
internal fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
}

private val INVALID_FILE_CHARS = "\\/:*?\"<>|"
private val AVIF_BRANDS = setOf("avif", "avis")
private val GENERIC_IMAGE_NAMES = setOf("image", "img", "pic", "photo", "picture")