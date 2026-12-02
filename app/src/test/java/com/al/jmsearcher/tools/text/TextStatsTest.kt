package com.al.jmsearcher.tools.text

import org.junit.Assert.assertEquals
import org.junit.Test

class TextStatsTest {

    @Test
    fun countsEnglishText() {
        val stats = TextStats.from("hello world")

        assertEquals(11, stats.characters)
        assertEquals(10, stats.charactersWithoutWhitespace)
        assertEquals(2, stats.words)
        assertEquals(1, stats.lines)
        assertEquals(11, stats.utf8Bytes)
    }

    @Test
    fun countsChineseTextByCharacter() {
        val stats = TextStats.from("你好 世界")

        assertEquals(5, stats.characters)
        assertEquals(4, stats.charactersWithoutWhitespace)
        // 中文没有空格分词，按“逐字计数”口径：你好世界 = 4
        assertEquals(4, stats.words)
        assertEquals(13, stats.utf8Bytes)
    }

    @Test
    fun countsLinesAndTrailingNewline() {
        val stats = TextStats.from("a\nb\n")

        assertEquals(4, stats.characters)
        assertEquals(3, stats.lines)
        assertEquals(2, stats.words)
    }

    @Test
    fun countsEmojiAsOneCharacter() {
        val stats = TextStats.from("😀")

        assertEquals(1, stats.characters)
        assertEquals(0, stats.words)
        assertEquals(4, stats.utf8Bytes)
    }

    @Test
    fun emptyTextHasZeroLines() {
        val stats = TextStats.from("")

        assertEquals(0, stats.characters)
        assertEquals(0, stats.lines)
        assertEquals(0, stats.utf8Bytes)
    }
}