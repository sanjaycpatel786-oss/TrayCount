package com.example.offlinepillcounter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PillCounterTest {
    @Test
    fun detectsBrightSaturatedCapsulesAgainstDarkTray() {
        val result = PillCounter.count(
            image(width = 100, height = 80) {
                coloredCircle(30, 40, 12, 225, 75, 110)
                coloredCircle(70, 40, 12, 90, 150, 220)
            },
            width = 100,
            height = 80
        )

        assertEquals(2, result.count)
        assertEquals(2, result.marks.size)
    }

    @Test
    fun countsTwoSeparateHighContrastObjects() {
        val result = PillCounter.count(
            image(width = 100, height = 80) {
                circle(25, 40, 12, 225)
                circle(70, 40, 12, 225)
            },
            width = 100,
            height = 80
        )

        assertEquals(2, result.count)
        assertEquals(2, result.marks.size)
        assertFalse(result.possibleOverlap)
        assertTrue(result.marks.all { it.centerX in 0f..1f && it.centerY in 0f..1f })
    }

    @Test
    fun countsElevenBrightObjectsWithoutCountingSmallReflections() {
        val result = PillCounter.count(
            image(width = 240, height = 160) {
                for (centerX in listOf(24, 60, 96, 132, 168, 204)) {
                    circle(centerX, 42, 12, 225)
                }
                for (centerX in listOf(42, 78, 114, 150, 186)) {
                    circle(centerX, 112, 12, 225)
                }
                circle(25, 78, 2, 225)
                circle(215, 78, 2, 225)
            },
            width = 240,
            height = 160
        )

        assertEquals(11, result.count)
        assertEquals(11, result.marks.size)
    }

    @Test
    fun splitsTouchingRoundObjectsAndWarnsForReview() {
        val result = PillCounter.count(
            image(width = 100, height = 80) {
                circle(38, 40, 14, 225)
                circle(62, 40, 14, 225)
            },
            width = 100,
            height = 80
        )

        assertEquals(2, result.count)
        assertTrue(result.possibleOverlap)
        assertTrue(result.message.contains("miss or double-count"))
    }

    @Test
    fun splitsDenseGridOfTouchingRoundObjectsAndWarnsForReview() {
        val result = PillCounter.count(
            image(width = 120, height = 100) {
                for (centerY in listOf(24, 50, 76)) {
                    for (centerX in listOf(30, 60, 90)) {
                        circle(centerX, centerY, 14, 225)
                    }
                }
            },
            width = 120,
            height = 100
        )

        assertEquals(9, result.count)
        assertEquals(result.count, result.marks.size)
        assertTrue(result.possibleOverlap)
    }

    @Test
    fun excludesObjectCutBySelectedTrayBoundaryAndWarnsForReview() {
        val result = PillCounter.count(
            image(width = 100, height = 80) {
                circle(20, 40, 10, 225)
                circle(55, 40, 8, 225)
            },
            width = 100,
            height = 80,
            region = ImageRegion(0.2f, 0.1f, 0.9f, 0.9f)
        )

        assertEquals(1, result.count)
        assertTrue(result.boundaryUncertain)
        assertTrue(result.message.contains("boundary"))
    }

    @Test
    fun reportsUncertainWhenOnlyForegroundObjectsTouchBoundary() {
        val result = PillCounter.count(
            image(width = 100, height = 80) {
                circle(2, 40, 12, 225)
            },
            width = 100,
            height = 80
        )

        assertEquals(0, result.count)
        assertTrue(result.marks.isEmpty())
        assertTrue(result.boundaryUncertain)
    }

    @Test
    fun flagsLargeJoinedRegionForManualReview() {
        val result = PillCounter.count(
            image(width = 100, height = 80) {
                rectangle(24, 20, 76, 60, 225)
            },
            width = 100,
            height = 80
        )

        assertTrue(result.count > 0)
        assertTrue(result.possibleOverlap)
    }

    @Test
    fun ignoresSmallBrightBackgroundNoise() {
        val result = PillCounter.count(
            image(width = 100, height = 80) {
                rectangle(20, 25, 22, 27, 225)
                circle(55, 42, 10, 225)
            },
            width = 100,
            height = 80
        )

        assertEquals(1, result.count)
    }

    @Test
    fun handlesEmptyImage() {
        val result = PillCounter.count(IntArray(100 * 80) { gray(40) }, 100, 80)

        assertEquals(0, result.count)
        assertTrue(result.marks.isEmpty())
    }

    @Test
    fun countsObjectsAtDifferentImageResolution() {
        val width = 240
        val height = 160
        val result = PillCounter.count(
            image(width, height) {
                circle(55, 80, 14, 225)
                circle(175, 80, 14, 225)
            },
            width,
            height
        )

        assertEquals(2, result.count)
        assertEquals(2, result.marks.size)
    }

    @Test
    fun countsOnlyObjectsInsideSelectedTrayRegion() {
        val result = PillCounter.count(
            image(width = 100, height = 80) {
                circle(8, 40, 10, 225)
                circle(50, 40, 10, 225)
                circle(92, 40, 10, 225)
            },
            width = 100,
            height = 80,
            region = ImageRegion(0.2f, 0.1f, 0.8f, 0.9f)
        )

        assertEquals(1, result.count)
        assertEquals(0.5f, result.marks.single().centerX, 0.05f)
        assertEquals(0.5f, result.marks.single().centerY, 0.05f)
    }

    private fun image(
        width: Int,
        height: Int,
        draw: TestImage.() -> Unit
    ): IntArray = TestImage(width, height).apply(draw).pixels

    private class TestImage(val width: Int, val height: Int) {
        val pixels = IntArray(width * height) { gray(35) }

        fun rectangle(left: Int, top: Int, right: Int, bottom: Int, value: Int) {
            for (y in top until bottom) {
                for (x in left until right) {
                    pixels[y * width + x] = gray(value)
                }
            }
        }

        fun circle(centerX: Int, centerY: Int, radius: Int, value: Int) {
            for (y in maxOf(0, centerY - radius)..minOf(height - 1, centerY + radius)) {
                for (x in maxOf(0, centerX - radius)..minOf(width - 1, centerX + radius)) {
                    if ((x - centerX) * (x - centerX) + (y - centerY) * (y - centerY) <=
                        radius * radius
                    ) {
                        pixels[y * width + x] = gray(value)
                    }
                }
            }
        }

        fun coloredCircle(
            centerX: Int,
            centerY: Int,
            radius: Int,
            red: Int,
            green: Int,
            blue: Int
        ) {
            val color = (0xff shl 24) or (red shl 16) or (green shl 8) or blue
            for (y in maxOf(0, centerY - radius)..minOf(height - 1, centerY + radius)) {
                for (x in maxOf(0, centerX - radius)..minOf(width - 1, centerX + radius)) {
                    if ((x - centerX) * (x - centerX) + (y - centerY) * (y - centerY) <=
                        radius * radius
                    ) {
                        pixels[y * width + x] = color
                    }
                }
            }
        }
    }

    companion object {
        private fun gray(value: Int): Int =
            (0xff shl 24) or (value shl 16) or (value shl 8) or value
    }
}
