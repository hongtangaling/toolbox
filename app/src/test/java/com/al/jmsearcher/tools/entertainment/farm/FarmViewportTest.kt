package com.al.jmsearcher.tools.entertainment.farm

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Test

class FarmViewportTest {

    private val viewSize = Size(width = 1000f, height = 500f)

    @Test
    fun `一倍缩放时不允许平移`() {
        assertEquals(
            Offset.Zero,
            clampViewOffset(Offset(50f, -20f), scale = 1f, viewSize = viewSize),
        )
    }

    @Test
    fun `放大后平移限制在内容范围内`() {
        assertEquals(
            Offset.Zero,
            clampViewOffset(Offset(40f, 30f), scale = 2f, viewSize = viewSize),
        )
        assertEquals(
            Offset(-1000f, -500f),
            clampViewOffset(Offset(-2000f, -3000f), scale = 2f, viewSize = viewSize),
        )
        assertEquals(
            Offset(-250f, -120f),
            clampViewOffset(Offset(-250f, -120f), scale = 2f, viewSize = viewSize),
        )
    }

    @Test
    fun `默认视角居中且不超出平移边界`() {
        assertEquals(Offset.Zero, centeredViewOffset(1f, viewSize))

        val centered = centeredViewOffset(2f, viewSize)
        assertEquals(Offset(-500f, -250f), centered)
        assertEquals(
            centered,
            clampViewOffset(centered, scale = 2f, viewSize = viewSize),
        )
    }

    @Test
    fun `以手势中心缩放时焦点位置保持不变`() {
        val centroid = Offset(300f, 200f)
        val offset = Offset(-100f, -50f)
        val oldScale = 1.5f
        val newScale = 2f
        val pointUnderCentroid = (centroid - offset) / oldScale

        val newOffset = zoomViewOffset(
            offset = offset,
            oldScale = oldScale,
            newScale = newScale,
            centroid = centroid,
            pan = Offset.Zero,
        )
        val screenPosition = newOffset + pointUnderCentroid * newScale

        assertEquals(centroid.x, screenPosition.x, 0.001f)
        assertEquals(centroid.y, screenPosition.y, 0.001f)
    }

    @Test
    fun `平移量叠加在缩放结果上`() {
        val zoomed = zoomViewOffset(
            offset = Offset.Zero,
            oldScale = 1f,
            newScale = 1f,
            centroid = Offset(100f, 100f),
            pan = Offset(30f, -20f),
        )
        assertEquals(Offset(30f, -20f), zoomed)
    }
}