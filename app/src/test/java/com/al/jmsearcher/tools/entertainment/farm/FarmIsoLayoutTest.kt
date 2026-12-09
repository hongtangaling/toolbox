package com.al.jmsearcher.tools.entertainment.farm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FarmIsoLayoutTest {

    private val width = 1080f
    private val height = width / FarmIsoLayout.ASPECT_RATIO
    private val layout = FarmIsoLayout(width, height)

    @Test
    fun `每块地的中心都能命中自己`() {
        for (row in 0 until layout.rows) {
            for (column in 0 until layout.columns) {
                val index = row * layout.columns + column
                val x = layout.centerX(column, row)
                val y = layout.centerY(column, row)
                assertEquals(index, layout.tileAt(x, y))
            }
        }
    }

    @Test
    fun `绘制顺序由远到近`() {
        val order = layout.drawOrder()
        assertEquals(9, order.size)
        assertEquals(listOf(0, 1, 3, 2, 4, 6, 5, 7, 8), order)
    }

    @Test
    fun `作物上方区域只在有作物时可以点中`() {
        val x = layout.centerX(0, 0)
        val y = layout.centerY(0, 0) - layout.cropSize * 0.8f

        assertEquals(0, layout.tileAt(x, y) { true })
        assertNull(layout.tileAt(x, y) { false })
    }

    @Test
    fun `前景作物的点击区域不会抢走后面地块的顶面`() {
        // 这个点落在 0 号地块顶面的右下部分，同时也在 1 号地块作物的贴图范围内。
        val x = layout.centerX(0, 0) + layout.tileWidth * 0.4f
        val y = layout.centerY(0, 0)
        assertEquals(0, layout.tileAt(x, y) { true })
    }

    @Test
    fun `空白区域不会命中任何地块`() {
        assertNull(layout.tileAt(width * 0.5f, height * 0.01f))
        assertNull(layout.tileAt(-10f, height / 2f))
        assertNull(layout.tileAt(width + 10f, height / 2f))
    }

    @Test
    fun `作物贴图不会被画布顶部裁掉`() {
        assertTrue(layout.topMargin > layout.cropSize)
        assertTrue(layout.topMargin - layout.cropSize >= 0f)
    }

    @Test
    fun `五乘五布局每块地都能命中自己`() {
        val expanded = FarmIsoLayout(width, height, columns = 5, rows = 5)
        assertEquals(25, expanded.drawOrder().size)
        for (row in 0 until expanded.rows) {
            for (column in 0 until expanded.columns) {
                val index = row * expanded.columns + column
                assertEquals(
                    index,
                    expanded.tileAt(expanded.centerX(column, row), expanded.centerY(column, row)),
                )
            }
        }
        assertTrue(expanded.topMargin > expanded.cropSize)
    }
}