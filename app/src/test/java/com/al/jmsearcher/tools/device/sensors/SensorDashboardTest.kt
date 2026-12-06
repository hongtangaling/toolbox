package com.al.jmsearcher.tools.device.sensors

import org.junit.Assert.assertEquals
import org.junit.Test

class SensorDashboardTest {

    @Test
    fun tiltDegreesIsZeroWhenFlat() {
        assertEquals(0f, tiltDegrees(0f, 9.8f), 0.001f)
    }

    @Test
    fun tiltDegreesMapsRightAngle() {
        assertEquals(90f, tiltDegrees(9.8f, 0f), 0.001f)
    }

    @Test
    fun tiltDegreesKeepsSign() {
        assertEquals(-45f, tiltDegrees(-1f, 1f), 0.001f)
    }

    @Test
    fun bubbleStaysCenteredWhenFlat() {
        assertEquals(0f to 0f, levelBubbleOffset(0f, 0f, 100f))
    }

    @Test
    fun bubbleScalesWithAcceleration() {
        assertEquals(50f to 0f, levelBubbleOffset(1f, 0f, 100f))
        assertEquals(0f to 25f, levelBubbleOffset(0f, 0.5f, 100f))
    }

    @Test
    fun bubbleClampsToRadius() {
        assertEquals(100f to 0f, levelBubbleOffset(10f, 0f, 100f))
        val (dx, dy) = levelBubbleOffset(2f, 2f, 100f)
        assertEquals(70.71f, dx, 0.01f)
        assertEquals(70.71f, dy, 0.01f)
    }

    @Test
    fun bubbleWithNoRadiusReturnsZero() {
        assertEquals(0f to 0f, levelBubbleOffset(5f, 5f, 0f))
        assertEquals(0f to 0f, levelBubbleOffset(5f, 5f, -1f))
    }

    @Test
    fun cardinalDirectionCoversEightSectors() {
        assertEquals("北", cardinalDirection(0f))
        assertEquals("东北", cardinalDirection(45f))
        assertEquals("东", cardinalDirection(90f))
        assertEquals("东南", cardinalDirection(135f))
        assertEquals("南", cardinalDirection(180f))
        assertEquals("西南", cardinalDirection(225f))
        assertEquals("西", cardinalDirection(270f))
        assertEquals("西北", cardinalDirection(315f))
    }

    @Test
    fun cardinalDirectionNormalizesAngles() {
        assertEquals("北", cardinalDirection(360f))
        assertEquals("北", cardinalDirection(350f))
        assertEquals("北", cardinalDirection(-10f))
        assertEquals("东", cardinalDirection(810f))
    }
}