package com.example.offlinepillcounter

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class TrayDetection(
    val region: ImageRegion,
    val confidence: Float
)

enum class TrayBoundarySource {
    SAVED,
    DETECTED
}

data class TrayBoundaryChoice(
    val region: ImageRegion,
    val source: TrayBoundarySource
)

object TrayBoundaryPolicy {
    fun choose(saved: ImageRegion?, detected: TrayDetection?): TrayBoundaryChoice? =
        when {
            saved != null -> TrayBoundaryChoice(saved, TrayBoundarySource.SAVED)
            detected != null -> TrayBoundaryChoice(detected.region, TrayBoundarySource.DETECTED)
            else -> null
        }
}

object TrayDetector {
    private const val MIN_PROFILE_CONTRAST = 8f
    private const val MIN_EDGE_CONTRAST = 9f
    private const val MIN_EDGE_BALANCE = 0.25f
    private const val MIN_DETECTION_CONFIDENCE = 0.25f
    private const val MIN_PAIR_SIZE = 0.25f
    private const val MAX_PAIR_SIZE = 0.99f
    private const val EDGE_INSET = 0.012f
    private const val MAX_CANDIDATES = 40
    private const val MAX_PAIRS = 24
    private const val SUPPORT_SAMPLES = 40

    fun detect(rgb: IntArray, width: Int, height: Int): TrayDetection? {
        require(width > 0 && height > 0)
        require(width.toLong() * height == rgb.size.toLong())
        if (width < 24 || height < 24) return null

        val luminance = IntArray(rgb.size) { index ->
            val color = rgb[index]
            val red = color shr 16 and 0xff
            val green = color shr 8 and 0xff
            val blue = color and 0xff
            (red * 299 + green * 587 + blue * 114) / 1000
        }

        val verticalEdges = findEdges(luminance, width, height, vertical = true)
        val horizontalEdges = findEdges(luminance, width, height, vertical = false)
        val verticalPairs = candidatePairs(verticalEdges, width)
        val horizontalPairs = candidatePairs(horizontalEdges, height)
        if (verticalPairs.isEmpty() || horizontalPairs.isEmpty()) return null

        var best: RectangleCandidate? = null
        for (verticalPair in verticalPairs) {
            for (horizontalPair in horizontalPairs) {
                val left = verticalPair.first.position
                val right = verticalPair.second.position
                val top = horizontalPair.first.position
                val bottom = horizontalPair.second.position
                val horizontalSupport = min(
                    edgeSupport(
                        luminance = luminance,
                        width = width,
                        height = height,
                        position = top,
                        vertical = false,
                        spanStart = left,
                        spanEnd = right
                    ),
                    edgeSupport(
                        luminance = luminance,
                        width = width,
                        height = height,
                        position = bottom,
                        vertical = false,
                        spanStart = left,
                        spanEnd = right
                    )
                )
                val verticalSupport = min(
                    edgeSupport(
                        luminance = luminance,
                        width = width,
                        height = height,
                        position = left,
                        vertical = true,
                        spanStart = top,
                        spanEnd = bottom
                    ),
                    edgeSupport(
                        luminance = luminance,
                        width = width,
                        height = height,
                        position = right,
                        vertical = true,
                        spanStart = top,
                        spanEnd = bottom
                    )
                )
                val weakestSupport = min(horizontalSupport, verticalSupport)
                if (weakestSupport < MIN_EDGE_CONTRAST) continue

                val edgeBalance = min(
                    horizontalSupport / max(horizontalSupport, verticalSupport),
                    verticalSupport / max(horizontalSupport, verticalSupport)
                )
                val pairBalance = min(verticalPair.balance, horizontalPair.balance)
                val score = weakestSupport * sqrt(edgeBalance * pairBalance)
                if (best == null || score > best.score) {
                    best = RectangleCandidate(
                        left = left,
                        top = top,
                        right = right,
                        bottom = bottom,
                        score = score,
                        confidence = (weakestSupport / 30f * sqrt(edgeBalance * pairBalance))
                            .coerceIn(0f, 1f)
                    )
                }
            }
        }

        val rectangle = best ?: return null
        if (rectangle.confidence < MIN_DETECTION_CONFIDENCE) return null
        val left = rectangle.left.toFloat() / width + EDGE_INSET
        val top = rectangle.top.toFloat() / height + EDGE_INSET
        val right = rectangle.right.toFloat() / width - EDGE_INSET
        val bottom = rectangle.bottom.toFloat() / height - EDGE_INSET
        if (right - left < MIN_PAIR_SIZE || bottom - top < MIN_PAIR_SIZE) return null
        return TrayDetection(
            ImageRegion(
                left = left.coerceIn(0f, 0.98f),
                top = top.coerceIn(0f, 0.98f),
                right = right.coerceIn(0.02f, 1f),
                bottom = bottom.coerceIn(0.02f, 1f)
            ),
            rectangle.confidence
        )
    }

    private fun findEdges(
        luminance: IntArray,
        width: Int,
        height: Int,
        vertical: Boolean
    ): List<Edge> {
        val axisLength = if (vertical) width else height
        val crossLength = if (vertical) height else width
        val offset = max(2, axisLength / 300)
        val start = (crossLength * 0.04f).toInt()
        val end = (crossLength * 0.96f).toInt()
        val stride = max(1, (end - start) / 480)
        val strengths = FloatArray(axisLength)

        for (position in offset until axisLength - offset) {
            val margin = max(offset + 1, (axisLength * 0.015f).toInt())
            if (position < margin || position >= axisLength - margin) continue
            var contrast = 0L
            var samples = 0
            var cross = start
            while (cross < end) {
                val before: Int
                val after: Int
                if (vertical) {
                    before = luminance[cross * width + position - offset]
                    after = luminance[cross * width + position + offset]
                } else {
                    before = luminance[(position - offset) * width + cross]
                    after = luminance[(position + offset) * width + cross]
                }
                contrast += abs(before - after)
                samples++
                cross += stride
            }
            if (samples > 0) strengths[position] = contrast.toFloat() / samples
        }

        val sorted = (1 until axisLength - 1)
            .filter { strengths[it] >= MIN_PROFILE_CONTRAST }
            .sortedByDescending { strengths[it] }
        val suppressionRadius = max(3, (axisLength * 0.008f).toInt())
        val selected = ArrayList<Edge>(MAX_CANDIDATES)
        for (position in sorted) {
            if (strengths[position] < strengths[position - 1] ||
                strengths[position] < strengths[position + 1]
            ) {
                continue
            }
            if (selected.none { abs(it.position - position) < suppressionRadius }) {
                selected.add(Edge(position, strengths[position]))
                if (selected.size == MAX_CANDIDATES) break
            }
        }
        return selected
    }

    private fun candidatePairs(edges: List<Edge>, axisLength: Int): List<EdgePair> {
        val pairs = ArrayList<EdgePair>()
        for (firstIndex in edges.indices) {
            for (secondIndex in firstIndex + 1 until edges.size) {
                val first = edges[firstIndex]
                val second = edges[secondIndex]
                val low = min(first.position, second.position)
                val high = max(first.position, second.position)
                val size = (high - low).toFloat() / axisLength
                if (size !in MIN_PAIR_SIZE..MAX_PAIR_SIZE) continue

                val weakerStrength = min(first.strength, second.strength)
                val strongerStrength = max(first.strength, second.strength)
                val balance = weakerStrength / strongerStrength
                if (weakerStrength < MIN_EDGE_CONTRAST || balance < MIN_EDGE_BALANCE) continue

                val lowEdge = if (first.position < second.position) first else second
                val highEdge = if (first.position < second.position) second else first
                pairs.add(
                    EdgePair(
                        first = lowEdge,
                        second = highEdge,
                        balance = balance,
                        score = sqrt(first.strength * second.strength) * balance
                    )
                )
            }
        }
        return pairs.sortedByDescending { it.score }.take(MAX_PAIRS)
    }

    private fun edgeSupport(
        luminance: IntArray,
        width: Int,
        height: Int,
        position: Int,
        vertical: Boolean,
        spanStart: Int,
        spanEnd: Int
    ): Float {
        val axisLength = if (vertical) width else height
        val offset = max(2, axisLength / 300)
        val span = spanEnd - spanStart
        if (span <= 2 * offset) return 0f

        var contrastSum = 0L
        var supportedSamples = 0
        for (sample in 0 until SUPPORT_SAMPLES) {
            val cross = spanStart + (sample + 0.5f) * span / SUPPORT_SAMPLES
            val crossPosition = cross.toInt()
            val before: Int
            val after: Int
            if (vertical) {
                before = luminance[crossPosition * width + position - offset]
                after = luminance[crossPosition * width + position + offset]
            } else {
                before = luminance[(position - offset) * width + crossPosition]
                after = luminance[(position + offset) * width + crossPosition]
            }
            val contrast = abs(before - after)
            contrastSum += contrast
            if (contrast >= MIN_EDGE_CONTRAST) supportedSamples++
        }
        val coverage = supportedSamples.toFloat() / SUPPORT_SAMPLES
        return contrastSum.toFloat() / SUPPORT_SAMPLES * sqrt(coverage)
    }

    private data class Edge(val position: Int, val strength: Float)
    private data class EdgePair(
        val first: Edge,
        val second: Edge,
        val balance: Float,
        val score: Float
    )
    private data class RectangleCandidate(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val score: Float,
        val confidence: Float
    )
}
