package com.al.jmsearcher.tools.network.jm

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** 本子下的一个章节。 */
data class JmChapter(
    /** photo id，可直接用于 `JM<id>` 查询。 */
    val id: String,
    val index: Int,
    val name: String,
)

/** 一个 JM 本子的元信息（仅查询，不分发内容）。 */
data class JmAlbum(
    val id: String,
    val name: String,
    val authors: List<String>,
    val tags: List<String>,
    val works: List<String>,
    val actors: List<String>,
    val description: String,
    val views: String,
    val likes: String,
    val commentCount: String,
    val chapters: List<JmChapter>,
    val coverUrl: String,
)

/** 接口或解析异常，[message] 可直接展示给用户。 */
open class JmQueryException(message: String) : Exception(message)

/** 接口正常响应，但该编号不存在。 */
class JmAlbumMissingException(jmId: String) :
    JmQueryException("未找到 JM 号 $jmId 对应的本子")

/** 接口正常响应，但该章节没有可用图片（常见于已下架或受限内容）。 */
class JmChapterMissingException(photoId: String) :
    JmQueryException("JM$photoId 暂无可预览的图片，可能已下架或无权访问")

/** 章节中的一页图片。 */
data class JmChapterPage(
    /** 从 1 开始的页码。 */
    val index: Int,
    /** 图片文件名，例如 `00001.webp`。 */
    val fileName: String,
    /** 需要还原的横向切片数量；0 表示原图未乱序。 */
    val segments: Int,
)

/** 一个章节的图片列表（仅用于预览与个人备份）。 */
data class JmChapterDetail(
    val photoId: String,
    val albumId: String,
    val name: String,
    val pages: List<JmChapterPage>,
    val scrambleId: Long,
)

/**
 * 从用户输入中解析出 JM 数字编号。
 *
 * 支持：`638635`、`JM638635`、`jm 638635`、
 * `https://.../album/638635`、`https://.../photo/412038`、`...?id=638635`。
 *
 * @return 纯数字编号；无法识别时返回 null。
 */
fun parseJmId(raw: String): String? {
    val text = raw.trim()
    if (text.isEmpty()) return null

    if (text.all { it.isDigit() }) return text.takeIf { it.length <= 12 }

    // JM638635 / jm 638635
    if (text.length >= 3 &&
        text[0].equals('j', ignoreCase = true) &&
        text[1].equals('m', ignoreCase = true)
    ) {
        val digits = text.substring(2).trim()
        if (digits.isNotEmpty() && digits.all { it.isDigit() }) return digits
    }

    // .../album/638635、.../photos/412038
    PHOTO_ALBUM_PATTERN.find(text)?.let { match ->
        return match.groupValues[1]
    }

    // ...?id=638635
    ID_PARAM_PATTERN.find(text)?.let { match ->
        return match.groupValues[1]
    }

    return null
}

/**
 * 解析已经 AES 解密后的 `/album` 响应 JSON。
 *
 * 接口返回的章节顺序并不保证，这里统一按 sort 升序排列；
 * album 没有章节时（接口返回空 series），按其自身 id 视为单章。
 */
fun parseJmAlbum(
    decryptedJson: String,
    coverBaseUrl: String,
    fallbackId: String = "",
): JmAlbum {
    val json = try {
        JSONObject(extractedObject(decryptedJson))
    } catch (error: JSONException) {
        throw JmQueryException("接口返回的数据格式异常")
    }

    val name = json.text("name")
    if (name.isEmpty()) throw JmQueryException("接口未返回本子信息")

    val id = json.text("id").ifEmpty { fallbackId }
    if (id.isEmpty()) throw JmQueryException("接口未返回本子编号")

    val chapters = buildList {
        val series = json.optJSONArray("series") ?: JSONArray()
        for (index in 0 until series.length()) {
            val item = series.optJSONObject(index) ?: continue
            val photoId = item.text("id")
            if (photoId.isEmpty()) continue
            add(
                JmChapter(
                    id = photoId,
                    index = item.text("sort").toIntOrNull() ?: (index + 1),
                    name = item.text("name"),
                ),
            )
        }
    }.sortedBy { it.index }

    val chapterList = chapters.ifEmpty {
        listOf(JmChapter(id = id, index = 1, name = name))
    }

    return JmAlbum(
        id = id,
        name = name,
        authors = json.stringList("author"),
        tags = json.stringList("tags"),
        works = json.stringList("works"),
        actors = json.stringList("actors"),
        description = json.text("description"),
        views = json.text("total_views"),
        likes = json.text("likes"),
        commentCount = json.text("comment_total"),
        chapters = chapterList,
        coverUrl = "$coverBaseUrl/media/albums/$id.jpg",
    )
}

/**
 * 解析已经 AES 解密后的 `/chapter` 响应 JSON。
 *
 * `images` 是图片文件名列表（如 `00001.webp`），每页的乱序切片数
 * 由 [JmScramble] 根据章节编号与文件名计算。
 */
fun parseJmChapter(
    decryptedJson: String,
    photoId: String,
    scrambleId: Long,
): JmChapterDetail {
    val json = try {
        JSONObject(extractedObject(decryptedJson))
    } catch (error: JSONException) {
        throw JmQueryException("接口返回的数据格式异常")
    }

    val images = json.stringList("images")
    if (images.isEmpty()) throw JmChapterMissingException(photoId)

    val numericId = photoId.toLongOrNull() ?: 0L
    val pages = images.mapIndexed { index, fileName ->
        JmChapterPage(
            index = index + 1,
            fileName = fileName,
            segments = JmScramble.segments(
                scrambleId = scrambleId,
                photoId = numericId,
                fileNameWithoutSuffix = fileName.substringBeforeLast('.', fileName),
            ),
        )
    }

    return JmChapterDetail(
        photoId = photoId,
        albumId = json.text("series_id").ifEmpty { photoId },
        name = json.text("name").ifEmpty { "JM$photoId" },
        pages = pages,
        scrambleId = scrambleId,
    )
}

private val PHOTO_ALBUM_PATTERN = Regex("(?:photos?|albums?)/(\\d+)", RegexOption.IGNORE_CASE)
private val ID_PARAM_PATTERN = Regex("[?&]id=(\\d+)", RegexOption.IGNORE_CASE)

/** 容忍接口响应前后的脏字符，截取第一个 `{` 到最后一个 `}`。 */
private fun extractedObject(raw: String): String {
    val start = raw.indexOf('{')
    val end = raw.lastIndexOf('}')
    if (start < 0 || end <= start) throw JmQueryException("接口返回的数据格式异常")
    return raw.substring(start, end + 1)
}

private fun JSONObject.text(key: String): String {
    if (!has(key) || isNull(key)) return ""
    return opt(key)?.toString()?.trim().orEmpty()
}

/** 兼容数组字段与空格分隔的字符串字段。 */
private fun JSONObject.stringList(key: String): List<String> = when (val value = opt(key)) {
    is JSONArray -> buildList {
        for (index in 0 until value.length()) {
            val item = value.opt(index)?.toString()?.trim().orEmpty()
            if (item.isNotEmpty()) add(item)
        }
    }

    is String -> value.split(' ', '\t', '\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    else -> emptyList()
}