package com.al.jmsearcher.tools.network.webgrab

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.ByteArrayInputStream

internal data class ParsedPage(
    val title: String,
    val text: String,
    val images: List<GrabImage>,
)

/**
 * 解析 HTML：提取可读正文与图片地址。
 *
 * 只处理服务端返回的静态 HTML，不执行 JavaScript；懒加载属性
 * （data-src / data-original / srcset）会尽量兼容。
 */
internal object WebPageParser {

    private const val DROP_SELECTOR =
        "script,style,noscript,template,svg,canvas,iframe,form,button,input,select,textarea,nav,footer,aside"
    private const val BLOCK_SELECTOR =
        "h1,h2,h3,h4,h5,h6,p,li,pre,blockquote,figcaption,td,th"
    private val IMAGE_ATTR_NAMES = listOf(
        "data-src",
        "data-original",
        "data-lazy-src",
        "data-url",
        "src",
    )

    fun parse(htmlBytes: ByteArray, baseUrl: String): ParsedPage {
        // charset 传 null，交给 Jsoup 根据 <meta charset> 自动识别。
        val document = Jsoup.parse(ByteArrayInputStream(htmlBytes), null, baseUrl)
        document.select(DROP_SELECTOR).remove()
        val container = document.selectFirst("article")
            ?: document.selectFirst("main")
            ?: document.body()
            ?: document
        return ParsedPage(
            title = document.title().trim().ifBlank { baseUrl },
            text = extractText(container),
            images = extractImages(document),
        )
    }

    internal fun extractText(container: Element): String {
        val blocks = mutableListOf<String>()
        for (element in container.select(BLOCK_SELECTOR)) {
            // 含嵌套块（li 里的 p、td 里的 p 等）时只取自己的直接文本，
            // 子块会在后面的迭代里单独输出，避免整段重复。
            val nested = element.select(BLOCK_SELECTOR)
            val value = if (nested.size > 1) {
                element.ownText().trim()
            } else if (element.tagName() == "pre") {
                element.wholeText().trim()
            } else {
                element.text().trim()
            }
            if (value.isNotEmpty()) blocks += value
        }

        val joined = if (blocks.isEmpty()) {
            container.text().trim()
        } else {
            blocks.distinctConsecutive().joinToString("\n\n")
        }
        return if (joined.length <= GRAB_MAX_TEXT_CHARS) {
            joined
        } else {
            joined.take(GRAB_MAX_TEXT_CHARS) + "\n\n…（内容过长，已截断）"
        }
    }

    internal fun extractImages(document: Document): List<GrabImage> {
        val baseUrl = document.baseUri()
        val result = LinkedHashMap<String, GrabImage>()
        for (element in document.select("img, source")) {
            if (result.size >= GRAB_MAX_HTML_IMAGES) break
            val candidate = when (element.tagName()) {
                "source" -> parseSrcset(element.attr("srcset"))
                    ?: parseSrcset(element.attr("data-srcset"))
                else -> firstImageCandidate(element)
            } ?: continue

            val absolute = resolveUrl(baseUrl, candidate) ?: continue
            if (!isSupportedImageUrl(absolute)) continue
            val key = absolute.substringBefore('#')
            if (key in result) continue

            val width = element.attr("width").toIntOrNull()?.takeIf { it > 0 }
            val height = element.attr("height").toIntOrNull()?.takeIf { it > 0 }
            // 明确的 1x1 埋点、小图标直接跳过；没有尺寸属性时保留，交给用户筛选。
            if (width != null && height != null && width <= 48 && height <= 48) continue

            result[key] = GrabImage(
                url = key,
                alt = element.attr("alt").trim(),
                width = width,
                height = height,
            )
        }
        return result.values.take(GRAB_MAX_IMAGES)
    }

    /**
     * 在 srcset 中选分辨率最高的候选。
     *
     * 支持 `1x/2x` 与 `400w/800w` 两种描述；没有描述时取第一个。
     */
    internal fun parseSrcset(value: String): String? {
        val trimmed = value.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("data:", ignoreCase = true)) return null
        return trimmed.split(',')
            .asSequence()
            .mapNotNull { part ->
                val tokens = part.trim().split(WHITESPACE)
                val url = tokens.firstOrNull()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                if (url.startsWith("data:", ignoreCase = true)) return@mapNotNull null
                val descriptor = tokens.getOrNull(1)?.lowercase()
                val weight = when {
                    descriptor == null -> 1.0
                    descriptor.endsWith("w") -> descriptor.dropLast(1).toDoubleOrNull() ?: 1.0
                    descriptor.endsWith("x") -> (descriptor.dropLast(1).toDoubleOrNull() ?: 1.0) * 1000.0
                    else -> 1.0
                }
                url to weight
            }
            .maxByOrNull { it.second }
            ?.first
    }

    internal fun resolveUrl(baseUrl: String, raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return baseUrl.toHttpUrlOrNull()?.resolve(trimmed)?.toString()
    }

    internal fun isSupportedImageUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("http://") || lower.startsWith("https://")
    }

    private fun firstImageCandidate(element: Element): String? {
        parseSrcset(element.attr("srcset"))?.let { return it }
        parseSrcset(element.attr("data-srcset"))?.let { return it }
        for (name in IMAGE_ATTR_NAMES) {
            val value = element.attr(name).trim()
            if (value.isNotEmpty() && !value.startsWith("data:", ignoreCase = true)) return value
        }
        return null
    }

    private fun List<String>.distinctConsecutive(): List<String> = buildList {
        var last: String? = null
        for (item in this@distinctConsecutive) {
            if (item != last) {
                add(item)
                last = item
            }
        }
    }

    private val WHITESPACE = Regex("\\s+")
}