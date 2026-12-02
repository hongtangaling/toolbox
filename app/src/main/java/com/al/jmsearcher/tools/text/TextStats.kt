package com.al.jmsearcher.tools.text

/**
 * 文本统计逻辑，与 UI 解耦，便于单元测试与复用。
 *
 * 统计口径：
 * - 字符数按 Unicode 码点计算（一个 emoji 算一个字符）；
 * - 词数 = 中日韩文字逐字计数 + 拉丁字母/数字连续串计数；
 * - 行数 = 换行符数量 + 1，空文本为 0。
 */
data class TextStats(
    val characters: Int,
    val charactersWithoutWhitespace: Int,
    val words: Int,
    val lines: Int,
    val utf8Bytes: Int,
) {
    companion object {
        private val CJK_CHAR = Regex("[㐀-䶿一-鿿豈-﫿]")
        private val LATIN_WORD = Regex("[\\p{L}\\p{N}_]+")

        fun from(text: String): TextStats {
            val cjkCount = CJK_CHAR.findAll(text).count()
            val withoutCjk = CJK_CHAR.replace(text, " ")
            val latinWordCount = LATIN_WORD.findAll(withoutCjk).count()

            return TextStats(
                characters = text.codePointCount(0, text.length),
                charactersWithoutWhitespace = text.codePoints()
                    .filter { !Character.isWhitespace(it) }
                    .count()
                    .toInt(),
                words = cjkCount + latinWordCount,
                lines = if (text.isEmpty()) 0 else text.count { it == '\n' } + 1,
                utf8Bytes = text.toByteArray(Charsets.UTF_8).size,
            )
        }
    }
}