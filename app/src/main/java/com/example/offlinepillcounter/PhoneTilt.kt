package com.example.offlinepillcounter

import kotlin.math.atan2
import kotlin.math.sqrt

object PhoneTilt {
    fun angleDegrees(x: Float, y: Float, z: Float): Float? {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return null
        if (sqrt(x * x + y * y + z * z) < 1f) return null
        return Math.toDegrees(
            atan2(sqrt(x * x + y * y).toDouble(), kotlin.math.abs(z).toDouble())
        ).toFloat()
    }

    fun isLevel(x: Float, y: Float, z: Float, toleranceDegrees: Float = 5f): Boolean {
        require(toleranceDegrees > 0f && toleranceDegrees < 90f)
        return angleDegrees(x, y, z)?.let { it <= toleranceDegrees } == true
    }
}
