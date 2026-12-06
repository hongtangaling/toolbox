package com.al.jmsearcher.tools.network.webgrab

import java.util.Locale

/**
 * robots.txt 中与当前 User-Agent 相关的一组规则。
 *
 * 只实现抓取需要的部分：Allow / Disallow / Crawl-delay。
 * 匹配采用最长规则优先，同样长时 Allow 优先。
 */
internal data class RobotsRules(
    val allow: List<String> = emptyList(),
    val disallow: List<String> = emptyList(),
    val crawlDelaySeconds: Double? = null,
) {

    /** [pathAndQuery] 以 `/` 开头，匹配规则时忽略域名。 */
    fun isAllowed(pathAndQuery: String): Boolean {
        val path = pathAndQuery.ifBlank { "/" }
        val allowLength = allow
            .filter { it.matches(path) }
            .maxOfOrNull { it.length }
            ?: -1
        val disallowLength = disallow
            .filter { it.matches(path) }
            .maxOfOrNull { it.length }
            ?: -1
        if (disallowLength < 0) return true
        return allowLength >= disallowLength
    }

    private fun String.matches(path: String): Boolean =
        isNotBlank() && toPathRegex().containsMatchIn(path)

    private fun String.toPathRegex(): Regex {
        val pattern = StringBuilder()
        for (index in indices) {
            val char = this[index]
            when (char) {
                '*' -> pattern.append(".*")
                '$' -> if (index == lastIndex) pattern.append('$') else pattern.append("\\$")
                else -> {
                    if (char in REGEX_SPECIAL_CHARS) pattern.append('\\')
                    pattern.append(char)
                }
            }
        }
        // 没有以 $ 结尾时按前缀匹配。
        val suffix = if (endsWith('$')) "" else ".*"
        return Regex("^$pattern$suffix")
    }

    private companion object {
        const val REGEX_SPECIAL_CHARS = "\\.[]{}()+-^?|"
    }
}

/**
 * 极简 robots.txt 解析器。
 *
 * - 只关心 User-Agent 为 `*` 或包含本工具标识的分组；
 * - 存在专用分组时忽略 `*` 分组（符合常见实现）；
 * - 解析失败或规则为空时视为允许。
 */
internal object RobotsTxtParser {

    private const val DEFAULT_AGENT = "toolboxcrawler"

    fun parse(text: String, userAgent: String = DEFAULT_AGENT): RobotsRules {
        val groups = mutableListOf<Group>()
        var current = Group()
        var expectingAgents = false

        fun flush() {
            if (current.agents.isNotEmpty()) groups += current
            current = Group()
        }

        text.lineSequence().forEach { rawLine ->
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) return@forEach
            val colon = line.indexOf(':')
            if (colon <= 0) return@forEach
            val key = line.substring(0, colon).trim().lowercase(Locale.ROOT)
            val value = line.substring(colon + 1).trim()
            when (key) {
                "user-agent" -> {
                    if (!expectingAgents && current.rules.isNotEmpty()) flush()
                    current.agents += normalizeAgent(value)
                    expectingAgents = true
                }

                "allow" -> {
                    expectingAgents = false
                    if (value.isNotEmpty()) current.allow += value
                }

                "disallow" -> {
                    expectingAgents = false
                    if (value.isNotEmpty()) current.disallow += value
                }

                "crawl-delay" -> {
                    expectingAgents = false
                    value.toDoubleOrNull()?.let { current.crawlDelay = it }
                }
            }
        }
        flush()

        val agent = userAgent.lowercase(Locale.ROOT)
        val specific = groups.filter { group ->
            group.agents.any { it != "*" && (agent == it || agent.contains(it)) }
        }
        val selected = if (specific.isNotEmpty()) {
            specific
        } else {
            groups.filter { "*" in it.agents }
        }

        return RobotsRules(
            allow = selected.flatMap { it.allow }.distinct(),
            disallow = selected.flatMap { it.disallow }.distinct(),
            crawlDelaySeconds = selected.mapNotNull { it.crawlDelay }.maxOrNull(),
        )
    }

    private fun normalizeAgent(value: String): String =
        value.substringBefore('/').trim().lowercase(Locale.ROOT)

    private class Group {
        val agents = mutableListOf<String>()
        val allow = mutableListOf<String>()
        val disallow = mutableListOf<String>()
        var crawlDelay: Double? = null

        val rules: List<String>
            get() = allow + disallow
    }
}