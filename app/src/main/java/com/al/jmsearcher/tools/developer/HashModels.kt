package com.al.jmsearcher.tools.developer

import java.io.InputStream
import java.security.MessageDigest

/**
 * 哈希工具的纯逻辑层。
 *
 * 文件摘要一次读取、同时喂给四个 [MessageDigest]，4 种结果只花一倍 IO。
 */

enum class HashAlgorithm(val label: String, val jcaName: String, val hexLength: Int) {
    MD5("MD5", "MD5", 32),
    SHA1("SHA-1", "SHA-1", 40),
    SHA256("SHA-256", "SHA-256", 64),
    SHA512("SHA-512", "SHA-512", 128),
    ;

    companion object {
        /** 按十六进制长度反查算法，用于判断粘贴的校验值属于哪一种。 */
        fun byHexLength(length: Int): HashAlgorithm? = values().firstOrNull { it.hexLength == length }
    }
}

/** 一次文件摘要的结果。 */
data class HashDigest(
    val byteCount: Long,
    val values: Map<HashAlgorithm, String>,
    val elapsedMillis: Long,
)

/** 计算文本的某一种摘要（UTF-8 编码）。 */
fun hashText(text: String, algorithm: HashAlgorithm): String =
    hex(MessageDigest.getInstance(algorithm.jcaName).digest(text.toByteArray(Charsets.UTF_8)))

/** 文本的四种摘要一次算完。 */
fun hashTextAll(text: String): Map<HashAlgorithm, String> = hashBytesAll(text.toByteArray(Charsets.UTF_8))

fun hashBytesAll(bytes: ByteArray): Map<HashAlgorithm, String> = HashAlgorithm.values()
    .associateWith { algorithm ->
        hex(MessageDigest.getInstance(algorithm.jcaName).digest(bytes))
    }

/**
 * 边读边算，四种摘要共用一次遍历。
 *
 * @param onProgress 已读字节数回调，调用方决定要不要用（逐块回调，别在里面做重活）。
 */
fun hashStream(input: InputStream, onProgress: ((Long) -> Unit)? = null): HashDigest {
    val startAt = System.currentTimeMillis()
    val digests = HashAlgorithm.values()
        .associateWith { MessageDigest.getInstance(it.jcaName) }
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    input.use { stream ->
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            digests.values.forEach { it.update(buffer, 0, read) }
            total += read
            onProgress?.invoke(total)
        }
    }
    return HashDigest(
        byteCount = total,
        values = digests.mapValues { (_, digest) -> hex(digest.digest()) },
        elapsedMillis = System.currentTimeMillis() - startAt,
    )
}

/** 去掉空白、大小写与 `SHA-256:` 前缀，只留十六进制字符。 */
fun normalizeHash(raw: String): String =
    raw.substringAfterLast(':')
        .filterNot { it.isWhitespace() }
        .lowercase()

/** 纯十六进制字符串才值得比对。 */
fun isHexHash(text: String): Boolean =
    text.isNotEmpty() && text.all { it in '0'..'9' || it in 'a'..'f' }

/** 返回与期望值一致的那个算法；没有匹配返回 null。 */
fun matchAlgorithm(expected: String, values: Map<HashAlgorithm, String>): HashAlgorithm? {
    val target = normalizeHash(expected)
    if (!isHexHash(target)) return null
    return values.entries.firstOrNull { it.value.equals(target, ignoreCase = true) }?.key
}

private fun hex(bytes: ByteArray): String {
    val out = StringBuilder(bytes.size * 2)
    for (byte in bytes) {
        val value = byte.toInt() and 0xFF
        out.append(HEX_DIGITS[value ushr 4])
        out.append(HEX_DIGITS[value and 0x0F])
    }
    return out.toString()
}

private val HEX_DIGITS = "0123456789abcdef".toCharArray()

/**
 * 1.5 KB 这种短写法，用于文件大小。
 *
 * 按 1000 进位，和系统文件管理器（SAF）显示的数字对得上，免得同一个文件出现两个大小。
 */
fun formatByteSize(bytes: Long): String = when {
    bytes < 1_000L -> "$bytes B"
    bytes < 1_000_000L -> "%.1f KB".format(bytes / 1_000.0)
    bytes < 1_000_000_000L -> "%.1f MB".format(bytes / 1_000_000.0)
    else -> "%.2f GB".format(bytes / 1_000_000_000.0)
}
