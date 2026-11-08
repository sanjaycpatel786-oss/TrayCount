package com.example.offlinepillcounter

data class PillMark(
    val centerX: Float,
    val centerY: Float,
    val radius: Float
)

data class ImageRegion(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    init {
        require(left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite())
        require(left >= 0f && top >= 0f && right <= 1f && bottom <= 1f)
        require(right > left && bottom > top)
    }

    companion object {
        val FULL_IMAGE = ImageRegion(0f, 0f, 1f, 1f)
    }
}

data class CountResult(
    val count: Int,
    val marks: List<PillMark>,
    val backgroundUncertain: Boolean,
    val possibleOverlap: Boolean,
    val boundaryUncertain: Boolean = false
) {
    val message: String
        get() = when {
            boundaryUncertain ->
                "An object touches the image or tray boundary and may be cut off. Check the framing and estimate."
            count == 0 -> "No clear pills found. Check contrast and tray."
            backgroundUncertain -> "Background or lighting may affect this estimate. Check every mark."
            possibleOverlap ->
                "Some pills touch or overlap. Marks may miss or double-count pills; check every mark."
            else -> "Estimated from this photo. Visually verify every pill."
        }
}
