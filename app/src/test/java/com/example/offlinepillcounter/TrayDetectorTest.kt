package com.example.offlinepillcounter

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrayDetectorTest {
    @Test
    fun keepsUserSavedBoundaryEvenWhenFreshDetectionIsHighConfidence() {
        val saved = ImageRegion(0.14f, 0.18f, 0.86f, 0.82f)
        val detected = TrayDetection(
            ImageRegion(0.04f, 0.06f, 0.96f, 0.94f),
            confidence = 0.9f
        )

        val choice = TrayBoundaryPolicy.choose(saved, detected)

        assertNotNull(choice)
        val selected = requireNotNull(choice)
        assertTrue(selected.source == TrayBoundarySource.SAVED)
        assertTrue(selected.region == saved)
    }

    @Test
    fun fallsBackToSavedBoundaryWhenFreshDetectionIsWeak() {
        val saved = ImageRegion(0.14f, 0.18f, 0.86f, 0.82f)
        val detected = TrayDetection(
            ImageRegion(0.04f, 0.06f, 0.96f, 0.94f),
            confidence = 0.4f
        )

        val choice = TrayBoundaryPolicy.choose(saved, detected)

        assertNotNull(choice)
        val selected = requireNotNull(choice)
        assertTrue(selected.source == TrayBoundarySource.SAVED)
        assertTrue(selected.region == saved)
    }

    @Test
    fun usesFreshDetectionWhenNoBoundaryHasBeenSavedYet() {
        val detected = TrayDetection(
            ImageRegion(0.12f, 0.1f, 0.88f, 0.9f),
            confidence = 0.8f
        )

        val choice = TrayBoundaryPolicy.choose(saved = null, detected = detected)

        assertNotNull(choice)
        val selected = requireNotNull(choice)
        assertTrue(selected.source == TrayBoundarySource.DETECTED)
        assertTrue(selected.region == detected.region)
    }

    @Test
    fun requestsManualBoundaryWhenNeitherSavedNorDetected() {
        assertNull(TrayBoundaryPolicy.choose(saved = null, detected = null))
    }

    @Test
    fun detectsContrastingRectangularTrayAroundContents() {
        val width = 200
        val height = 160
        val pixels = IntArray(width * height) { gray(35) }
        fillRect(pixels, width, left = 30, top = 24, right = 170, bottom = 136, value = 110)
        fillCircle(pixels, width, height, centerX = 82, centerY = 76, radius = 9, value = 235)

        val detection = TrayDetector.detect(pixels, width, height)

        assertNotNull(detection)
        val region = requireNotNull(detection).region
        assertTrue(region.left in 0.12f..0.2f)
        assertTrue(region.top in 0.08f..0.18f)
        assertTrue(region.right in 0.8f..0.88f)
        assertTrue(region.bottom in 0.78f..0.9f)
        assertTrue(detection.confidence > 0f)
    }

    @Test
    fun returnsNoDetectionWhenThereIsNoVisibleTrayEdge() {
        val pixels = IntArray(200 * 160) { gray(45) }

        assertNull(TrayDetector.detect(pixels, 200, 160))
    }

    @Test
    fun rejectsWeakDisconnectedLinesThatDoNotFormAClosedTray() {
        val width = 200
        val height = 160
        val pixels = IntArray(width * height) { gray(45) }
        for (y in 25 until 135) {
            pixels[y * width + 34] = gray(100)
            pixels[y * width + 165] = gray(100)
        }
        for (x in 30 until 80) {
            pixels[24 * width + x] = gray(100)
            pixels[136 * width + x] = gray(100)
        }

        assertNull(TrayDetector.detect(pixels, width, height))
    }

    @Test
    fun detectedTrayRegionExcludesObjectsOutsideTrayFromCount() {
        val width = 200
        val height = 160
        val pixels = IntArray(width * height) { gray(35) }
        fillRect(pixels, width, left = 30, top = 24, right = 170, bottom = 136, value = 110)
        fillCircle(pixels, width, height, centerX = 12, centerY = 80, radius = 9, value = 235)
        fillCircle(pixels, width, height, centerX = 82, centerY = 72, radius = 9, value = 235)
        fillCircle(pixels, width, height, centerX = 118, centerY = 92, radius = 9, value = 235)
        fillCircle(pixels, width, height, centerX = 188, centerY = 80, radius = 9, value = 235)

        val detection = requireNotNull(TrayDetector.detect(pixels, width, height))
        val result = PillCounter.count(pixels, width, height, detection.region)

        assertTrue("Expected only the two pills inside the detected tray", result.count == 2)
    }

    private fun fillRect(
        pixels: IntArray,
        width: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        value: Int
    ) {
        for (y in top until bottom) {
            for (x in left until right) {
                pixels[y * width + x] = gray(value)
            }
        }
    }

    private fun fillCircle(
        pixels: IntArray,
        width: Int,
        height: Int,
        centerX: Int,
        centerY: Int,
        radius: Int,
        value: Int
    ) {
        for (y in maxOf(0, centerY - radius)..minOf(height - 1, centerY + radius)) {
            for (x in maxOf(0, centerX - radius)..minOf(width - 1, centerX + radius)) {
                val dx = x - centerX
                val dy = y - centerY
                if (dx * dx + dy * dy <= radius * radius) {
                    pixels[y * width + x] = gray(value)
                }
            }
        }
    }

    private fun gray(value: Int): Int =
        (0xff shl 24) or (value shl 16) or (value shl 8) or value
}
