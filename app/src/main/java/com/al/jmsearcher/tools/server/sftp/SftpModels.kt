package com.al.jmsearcher.tools.server.sftp

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.SftpException
import java.nio.charset.Charset

/** 远程文件列表的排序方式，目录始终排在文件前面。 */
internal enum class SftpSort(val label: String) {
    Name("名称"),
    Modified("修改时间"),
    Size("大小"),
}

/** 一次目录列举中的远程条目。 */
internal data class SftpEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val isLink: Boolean,
    val size: Long,
    val modifiedSeconds: Long,
    val permissions: String,
    val longName: String,
    val accessedSeconds: Long = 0L,
    val uid: Long = -1L,
    val gid: Long = -1L,
    val linkTarget: String? = null,
)

/** 操作完成后显示在文件列表底部的一条提示。 */
internal data class SftpFeedback(
    val text: String,
    val isError: Boolean = false,
)

/** 剪贴板中的操作类型：复制后粘贴会生成副本，剪切后粘贴会移动原项目。 */
internal enum class SftpClipboardMode(val label: String) {
    Copy("复制"),
    Cut("剪切"),
}

/** 一次复制或剪切操作记录在内存中的远程条目，断开连接后立即丢弃。 */
internal data class SftpClipboard(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val mode: SftpClipboardMode,
)

/** 用户收藏的远程目录，按服务器地址与端口区分，保存在本机 DataStore 中。 */
internal data class SftpBookmark(
    val host: String,
    val port: Int,
    val path: String,
    val addedAt: Long,
)

/** 文本预览结果；[truncated] 表示只显示了文件开头的一部分。 */
internal data class SftpPreviewText(
    val text: String,
    val truncated: Boolean,
)

/** 判断 [candidate] 是否就是 [ancestor] 或位于其子目录中。 */
internal fun isSameOrChildPath(ancestor: String, candidate: String): Boolean {
    val parent = normalizeRemotePath(ancestor)
    val child = normalizeRemotePath(candidate)
    if (parent == "/") return true
    return child == parent || child.startsWith("$parent/")
}

/** 详情对话框中展示的类型名称；符号链接优先于文件夹 / 文件。 */
internal fun sftpEntryTypeLabel(entry: SftpEntry): String = when {
    entry.isLink -> "符号链接"
    entry.isDirectory -> "文件夹"
    else -> "文件"
}

/**
 * 过滤隐藏文件、排序并截断到 [limit] 条。
 *
 * 目录永远排在文件前面；名称排序不区分大小写，但大小写不同的同名项保持稳定顺序。
 */
internal fun sortSftpEntries(
    entries: List<SftpEntry>,
    sort: SftpSort,
    showHidden: Boolean,
    limit: Int = Int.MAX_VALUE,
): List<SftpEntry> {
    val comparator = Comparator<SftpEntry> { left, right ->
        if (left.isDirectory != right.isDirectory) {
            return@Comparator if (left.isDirectory) -1 else 1
        }
        when (sort) {
            SftpSort.Name -> {
                val byName = left.name.compareTo(right.name, ignoreCase = true)
                if (byName != 0) byName else left.name.compareTo(right.name)
            }

            SftpSort.Modified -> right.modifiedSeconds.compareTo(left.modifiedSeconds)
            SftpSort.Size -> right.size.compareTo(left.size)
        }
    }
    return entries.asSequence()
        .filter { it.name != "." && it.name != ".." }
        .filter { showHidden || !it.name.startsWith(".") }
        .sortedWith(comparator)
        .take(limit.coerceAtLeast(0))
        .toList()
}

/** 返回远程绝对路径的父目录；根目录返回 `/`。 */
internal fun remoteParentPath(path: String): String {
    val normalized = path.trimEnd('/')
    if (normalized.isEmpty()) return "/"
    val slash = normalized.lastIndexOf('/')
    return if (slash <= 0) "/" else normalized.substring(0, slash)
}

/** 拼接远程子项路径，兼容根目录与末尾带 `/` 的输入。 */
internal fun remoteChildPath(parent: String, name: String): String {
    val base = parent.trimEnd('/')
    return if (base.isEmpty()) "/$name" else "$base/$name"
}

/**
 * 归一化远程绝对路径：折叠 `.`、`..` 与重复的斜杠。
 *
 * 有些服务器（例如精简的 SFTP 实现）不支持 `realpath`，此时改用客户端缓存的
 * 工作目录；这里负责把 `/home/user/.` 之类的形式整理成可直接显示的路径。
 */
internal fun normalizeRemotePath(path: String): String {
    val trimmed = path.trim()
    if (trimmed.isEmpty()) return "/"
    val segments = ArrayDeque<String>()
    for (part in trimmed.split('/')) {
        when (part) {
            "", "." -> Unit
            ".." -> segments.removeLastOrNull()
            else -> segments.addLast(part)
        }
    }
    return "/" + segments.joinToString("/")
}

/**
 * 把路径输入框的内容解析成绝对路径，供目录跳转使用。
 *
 * 支持绝对路径、`~` 家目录以及相对当前目录的输入；空输入返回 null。
 */
internal fun resolveSftpPathInput(currentPath: String, input: String): String? {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed == "~" || trimmed.startsWith("~/")) return trimmed
    val absolute = if (trimmed.startsWith("/")) trimmed else remoteChildPath(currentPath, trimmed)
    return normalizeRemotePath(absolute)
}

/** 识别常见图片格式的魔数；用于决定预览时按图片还是文本处理。 */
internal fun looksLikePreviewImage(bytes: ByteArray): Boolean {
    if (bytes.size >= 8 &&
        bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() &&
        bytes[2] == 'N'.code.toByte() && bytes[3] == 'G'.code.toByte() &&
        bytes[4] == 0x0D.toByte() && bytes[5] == 0x0A.toByte() &&
        bytes[6] == 0x1A.toByte() && bytes[7] == 0x0A.toByte()
    ) {
        return true
    }
    if (bytes.size >= 3 &&
        bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
    ) {
        return true
    }
    if (bytes.size >= 6) {
        val header = String(bytes, 0, 6, Charsets.US_ASCII)
        if (header == "GIF87a" || header == "GIF89a") return true
    }
    if (bytes.size >= 12) {
        val riff = String(bytes, 0, 4, Charsets.US_ASCII)
        val webp = String(bytes, 8, 4, Charsets.US_ASCII)
        if (riff == "RIFF" && webp == "WEBP") return true
    }
    return bytes.size >= 2 && bytes[0] == 'B'.code.toByte() && bytes[1] == 'M'.code.toByte()
}

/**
 * 把文件内容解码成可显示的文本。
 *
 * 含 NUL 或大量控制字符的内容视为二进制并返回 null；优先按 UTF-8 严格解码，
 * 失败后回退到 GBK，最后以 ISO-8859-1 兜底。超过 [maxChars] 的部分会被截断。
 */
internal fun decodePreviewText(
    bytes: ByteArray,
    maxChars: Int = MAX_PREVIEW_TEXT_CHARS,
): SftpPreviewText? {
    if (bytes.isEmpty()) return SftpPreviewText("", false)
    val probe = bytes.copyOfRange(0, minOf(bytes.size, PREVIEW_PROBE_BYTES))
    if (probe.any { it == 0.toByte() }) return null
    // Byte 是有符号的，高位字节会变成负数，必须先转成无符号值再判断。
    val controlCount = probe.count { byte ->
        val value = byte.toInt() and 0xFF
        value < 0x09 || (value > 0x0D && value < 0x20)
    }
    if (controlCount * 20 > probe.size) return null

    val text = decodeStrict(bytes, Charsets.UTF_8)
        ?: runCatching { Charset.forName("GBK") }.getOrNull()?.let { decodeStrict(bytes, it) }
        ?: String(bytes, Charsets.ISO_8859_1)
    val cleaned = text.removePrefix("﻿").replace("\r\n", "\n")
    if (cleaned.length <= maxChars) return SftpPreviewText(cleaned, truncated = false)
    return SftpPreviewText(cleaned.take(maxChars), truncated = true)
}

private fun decodeStrict(bytes: ByteArray, charset: java.nio.charset.Charset): String? = runCatching {
    charset.newDecoder()
        .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
        .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
        .decode(java.nio.ByteBuffer.wrap(bytes))
        .toString()
}.getOrNull()

/** 新建 / 重命名时对远程文件名的校验，返回 null 表示合法。 */
internal fun sftpNameError(name: String): String? = when {
    name.isBlank() -> "名称不能为空"
    name == "." || name == ".." -> "名称不能是 . 或 .."
    name.contains('/') -> "名称不能包含 /"
    name.any { it.code < 32 } -> "名称不能包含控制字符"
    name.length > MAX_SFTP_NAME_LENGTH -> "名称不能超过 $MAX_SFTP_NAME_LENGTH 个字符"
    else -> null
}

/** 上传前把系统选择器给出的显示名清理成可用的远程文件名。 */
internal fun sanitizeSftpUploadName(raw: String): String {
    val base = raw.substringAfterLast('/').substringAfterLast('\\')
    val cleaned = base
        .replace(Regex("\\p{Cntrl}"), "_")
        .trim()
    val usable = when {
        cleaned.isEmpty() || cleaned == "." || cleaned == ".." -> "upload.bin"
        cleaned.length > MAX_SFTP_NAME_LENGTH -> cleaned.take(MAX_SFTP_NAME_LENGTH)
        else -> cleaned
    }
    return usable
}

/** 本地保存时去掉路径分隔符与 Windows 不允许的字符，避免目录穿越。 */
internal fun sanitizeSftpDownloadName(raw: String): String {
    val base = raw.substringAfterLast('/').substringAfterLast('\\')
    val cleaned = base
        .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
        .trim()
        .trimEnd('.', ' ')
    if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") return "download.bin"
    if (cleaned.length <= MAX_LOCAL_NAME_LENGTH) return cleaned

    val dot = cleaned.lastIndexOf('.')
    val extension = if (dot >= 0 && cleaned.length - dot <= 12) cleaned.substring(dot) else ""
    val stem = if (extension.isEmpty()) cleaned else cleaned.substring(0, dot)
    return stem.take((MAX_LOCAL_NAME_LENGTH - extension.length).coerceAtLeast(1)) + extension
}

/** 在已有名称集合中生成不冲突的名称，冲突时追加 ` (1)`、` (2)`。 */
internal fun uniqueSftpName(desired: String, existing: Collection<String>): String {
    if (desired !in existing) return desired
    var index = 1
    while (true) {
        val candidate = withSftpSuffix(desired, index)
        if (candidate !in existing) return candidate
        index++
    }
}

private fun withSftpSuffix(name: String, index: Int): String {
    val dot = name.lastIndexOf('.')
    return if (dot > 0) {
        "${name.substring(0, dot)} ($index)${name.substring(dot)}"
    } else {
        "$name ($index)"
    }
}

/** 把 SFTP 异常转换成适合界面展示的中文说明。 */
internal fun mapSftpError(error: Throwable, action: String): String {
    val sftp = generateSequence(error) { it.cause }
        .filterIsInstance<SftpException>()
        .firstOrNull()
    if (sftp != null) {
        val detail = when (sftp.id) {
            ChannelSftp.SSH_FX_NO_SUCH_FILE -> "文件或目录不存在"
            ChannelSftp.SSH_FX_PERMISSION_DENIED -> "权限不足"
            ChannelSftp.SSH_FX_NO_CONNECTION,
            ChannelSftp.SSH_FX_CONNECTION_LOST,
            -> "连接已断开"
            ChannelSftp.SSH_FX_OP_UNSUPPORTED -> "服务器不支持该操作"
            ChannelSftp.SSH_FX_FAILURE -> "服务器拒绝了该操作"
            else -> sftp.message?.takeIf { it.isNotBlank() } ?: "SFTP 错误 ${sftp.id}"
        }
        return "${action}失败：$detail"
    }
    val message = error.message?.takeIf { it.isNotBlank() } ?: "连接中断"
    return "${action}失败：$message"
}

internal const val MAX_SFTP_NAME_LENGTH = 255
internal const val MAX_PREVIEW_BYTES = 12 * 1024 * 1024
internal const val MAX_PREVIEW_TEXT_CHARS = 200_000
private const val PREVIEW_PROBE_BYTES = 8192
private const val MAX_LOCAL_NAME_LENGTH = 120