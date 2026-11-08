package com.example.offlinepillcounter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneTiltTest {
    @Test
    fun phoneWithGravityNormalToCameraPlaneIsLevel() {
        assertTrue(PhoneTilt.isLevel(0f, 0f, -9.81f))
    }

    @Test
    fun tiltBeyondFiveDegreesIsRejected() {
        assertFalse(PhoneTilt.isLevel(1.2f, 0f, 9.7f))
    }

    @Test
    fun invalidGravitySampleHasNoAngle() {
        assertEquals(null, PhoneTilt.angleDegrees(0f, 0f, 0f))
    }
}
