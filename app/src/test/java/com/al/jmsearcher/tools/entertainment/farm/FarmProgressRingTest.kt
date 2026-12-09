package com.al.jmsearcher.tools.entertainment.farm

import org.junit.Assert.assertEquals
import org.junit.Test

class FarmProgressRingTest {

    @Test
    fun `进度为零时不画任何边`() {
        val fractions = progressEdgeFractions(listOf(100f, 100f, 100f, 100f), 0f)
        assertEquals(listOf(0f, 0f, 0f, 0f), fractions)
    }

    @Test
    fun `一半进度画满两条边`() {
        val fractions = progressEdgeFractions(listOf(100f, 100f, 100f, 100f), 0.5f)
        assertEquals(listOf(1f, 1f, 0f, 0f), fractions)
    }

    @Test
    fun `不足半条边的剩余长度会按比例画到当前边`() {
        val fractions = progressEdgeFractions(listOf(100f, 100f, 100f, 100f), 0.375f)
        assertEquals(listOf(1f, 0.5f, 0f, 0f), fractions)
    }

    @Test
    fun `进度为一时四条边画满`() {
        val fractions = progressEdgeFractions(listOf(100f, 100f, 100f, 100f), 1f)
        assertEquals(listOf(1f, 1f, 1f, 1f), fractions)
    }

    @Test
    fun `超出范围的进度会被截断`() {
        assertEquals(
            listOf(1f, 1f, 1f, 1f),
            progressEdgeFractions(listOf(100f, 100f, 100f, 100f), 1.8f),
        )
        assertEquals(
            listOf(0f, 0f, 0f, 0f),
            progressEdgeFractions(listOf(100f, 100f, 100f, 100f), -0.4f),
        )
    }

    @Test
    fun `边长不等时按总长度分配`() {
        val fractions = progressEdgeFractions(listOf(10f, 30f, 10f, 30f), 0.5f)
        assertEquals(listOf(1f, 1f, 0f, 0f), fractions)
    }

    @Test
    fun `边长全为零时返回全零而不是除零`() {
        val fractions = progressEdgeFractions(listOf(0f, 0f, 0f, 0f), 0.6f)
        assertEquals(listOf(0f, 0f, 0f, 0f), fractions)
    }
}