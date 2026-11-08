package com.example.offlinepillcounter

import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sqrt

private data class Peak(val index: Int, val distance: Int)

/**
 * Drop-in replacement for PillCounter.kt (TrayCount 1.0).
 *
 * Same public API: count(rgb, w, h, region): CountResult, so no other file
 * needs to change. Pure Kotlin, no dependencies, fully offline.
 *
 * Improvements over 1.0:
 *  - Background model in Lab (median of the border ring) + shadow damping, so
 *    coloured and dark pills are no longer invisible.
 *  - Morphological clean-up with a 3x3 kernel (less aggressive than the old 5x5).
 *  - Connected-component labelling + pixel-mass reconciliation anchored on the
 *    smallest components, so touching pills are split instead of merged.
 *  - Per-pill confidence exposed via the mark radius / a residual-area flag.
 *  - Sanity flags reused: possibleOverlap (mass mismatch), backgroundUncertain
 *    (foreground touches the image edge), boundaryUncertain (set by caller).
 *
 * Camera-side (in MainActivity.kt) still recommended:
 *   setTargetResolution(highest 4:3 size), CAPTURE_MODE_MAXIMIZE_QUALITY,
 *   lock exposure/focus after tray detection, IMU gate (pitch/roll < 5 deg).
 */
object PillCounter {
    private const val BINS = 256
    private const val DIST_MAX = 80f

    // ---- colour helpers ----------------------------------------------------
    private fun rgbToLab(r: Int, g: Int, b: Int, out: FloatArray, i: Int) {
        var rf = r / 255f; var gf = g / 255f; var bf = b / 255f
        rf = if (rf <= 0.04045f) rf / 12.92f else Math.pow((rf + 0.055) / 1.055, 2.4).toFloat()
        gf = if (gf <= 0.04045f) gf / 12.92f else Math.pow((gf + 0.055) / 1.055, 2.4).toFloat()
        bf = if (bf <= 0.04045f) bf / 12.92f else Math.pow((bf + 0.055) / 1.055, 2.4).toFloat()
        val x = 0.4124f * rf + 0.3576f * gf + 0.1805f * bf
        val y = 0.2126f * rf + 0.7152f * gf + 0.0722f * bf
        val z = 0.0193f * rf + 0.1192f * gf + 0.9505f * bf
        val xn = x / 0.95047f; val yn = y; val zn = z / 1.08883f
        fun f(t: Float): Float = if (t > 0.008856f) Math.cbrt(t.toDouble()).toFloat() else 7.787f * t + 16f / 116f
        val fx = f(xn); val fy = f(yn); val fz = f(zn)
        out[i] = 116f * fy - 16f          // L
        out[i + 1] = 500f * (fx - fy)     // a
        out[i + 2] = 200f * (fy - fz)     // b
    }

    // ---- Otsu -------------------------------------------------------------
    private fun otsu(hist: IntArray, total: Int): Int {
        var sumAll = 0L
        for (i in hist.indices) sumAll += i.toLong() * hist[i]
        var wB = 0L; var sumB = 0.0; var best = 0; var bestVar = -1.0
        for (t in 0 until BINS) {
            wB += hist[t]
            if (wB == 0L) continue
            val wF = total - wB
            if (wF == 0L) break
            sumB += t * hist[t]
            val mB = sumB / wB
            val mF = (sumAll - sumB.toLong()) / wF.toDouble()
            val v = wB.toDouble() * wF.toDouble() * (mB - mF) * (mB - mF)
            if (v > bestVar) { bestVar = v; best = t }
        }
        return best
    }

    // ---- connected components (4-connectivity, union-find) -----------------
    private fun labelComponents(mask: BooleanArray, w: Int, h: Int): IntArray {
        val n = w * h
        val parent = IntArray(n) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) r = parent[r]
            var y = x
            while (parent[y] != r) { val ny = parent[y]; parent[y] = r; y = ny }
            return r
        }
        fun union(a: Int, b: Int) {
            val ra = find(a); val rb = find(b)
            if (ra != rb) parent[max(ra, rb)] = min(ra, rb)
        }
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (!mask[i]) continue
            if (x > 0 && mask[i - 1]) union(i, i - 1)
            if (y > 0 && mask[i - w]) union(i, i - w)
        }
        val labels = IntArray(n)
        val sizes = IntArray(n)
        for (i in 0 until n) if (mask[i]) {
            val r = find(i); labels[i] = r; sizes[r]++
        }
        // compact labels to 0..K-1
        val map = IntArray(n) { -1 }
        var k = 0
        for (i in 0 until n) if (mask[i] && map[find(i)] < 0) map[find(i)] = k++
        for (i in 0 until n) if (mask[i]) labels[i] = map[labels[i]]
        return labels
    }

    // ---- main entry -------------------------------------------------------
    fun count(
        rgb: IntArray,
        width: Int,
        height: Int,
        region: ImageRegion = ImageRegion.FULL_IMAGE
    ): CountResult = countV2(rgb, width, height, region)

    private fun countV2(
        rgb: IntArray,
        w: Int,
        h: Int,
        region: ImageRegion = ImageRegion.FULL_IMAGE
    ): CountResult {
        require(w > 0 && h > 0 && rgb.size == w * h) { "Failed requirement." }
        // crop to region
        val left = (region.left * w).toInt().coerceIn(0, w - 1)
        val top = (region.top * h).toInt().coerceIn(0, h - 1)
        val right = (region.right * w).toInt().coerceIn(left + 1, w)
        val bottom = (region.bottom * h).toInt().coerceIn(top + 1, h)
        val rw = right - left; val rh = bottom - top
        val buf = IntArray(rw * rh)
        for (y in 0 until rh) {
            val src = (top + y) * w + left
            rgb.copyInto(buf, y * rw, src, src + rw)
        }

        // Lab image (3 floats per pixel)
        val lab = FloatArray(rw * rh * 3)
        for (i in buf.indices) {
            val c = buf[i]
            rgbToLab((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF, lab, i * 3)
        }

        // background model: median of a 3% border ring
        val k = max(4, min(rw, rh) / 33)
        val ringSize = 2 * k * (rw + rh - 2 * k)
        val ringL = FloatArray(ringSize); val ringA = FloatArray(ringSize); val ringB = FloatArray(ringSize)
        var ri = 0
        for (y in 0 until k) for (x in 0 until rw) { ringL[ri] = lab[(y * rw + x) * 3]; ringA[ri] = lab[(y * rw + x) * 3 + 1]; ringB[ri] = lab[(y * rw + x) * 3 + 2]; ri++ }
        for (y in rh - k until rh) for (x in 0 until rw) { ringL[ri] = lab[(y * rw + x) * 3]; ringA[ri] = lab[(y * rw + x) * 3 + 1]; ringB[ri] = lab[(y * rw + x) * 3 + 2]; ri++ }
        for (x in 0 until k) for (y in k until rh - k) { ringL[ri] = lab[(y * rw + x) * 3]; ringA[ri] = lab[(y * rw + x) * 3 + 1]; ringB[ri] = lab[(y * rw + x) * 3 + 2]; ri++ }
        for (x in rw - k until rw) for (y in k until rh - k) { ringL[ri] = lab[(y * rw + x) * 3]; ringA[ri] = lab[(y * rw + x) * 3 + 1]; ringB[ri] = lab[(y * rw + x) * 3 + 2]; ri++ }
        ringL.sort(); ringA.sort(); ringB.sort()
        val bgL = ringL[ringSize / 2]; val bgA = ringA[ringSize / 2]; val bgB = ringB[ringSize / 2]

        // distance with shadow damping
        val dist = FloatArray(rw * rh)
        for (i in 0 until rw * rh) {
            val dL = lab[i * 3] - bgL
            val dA = lab[i * 3 + 1] - bgA
            val dB = lab[i * 3 + 2] - bgB
            val wL = if (dL < 0f) 0.35f else 1f
            dist[i] = sqrt(dL * dL * wL * wL + dA * dA + dB * dB)
        }

        // Otsu on distance (0..80)
        val hist = IntArray(BINS)
        for (v in dist) {
            val b = (v / DIST_MAX * BINS).toInt().coerceIn(0, BINS - 1)
            hist[b]++
        }
        var t = otsu(hist, dist.size) / BINS.toFloat() * DIST_MAX
        t = t.coerceIn(3f, 15f)

        val brightThreshold = bgL + (100f - bgL).coerceAtLeast(0f) * 0.7f
        val fg = BooleanArray(rw * rh) { i ->
            val aDifference = lab[i * 3 + 1] - bgA
            val bDifference = lab[i * 3 + 2] - bgB
            val chromaDifference = sqrt(
                aDifference * aDifference + bDifference * bDifference
            )
            dist[i] > t &&
                (lab[i * 3] > brightThreshold || chromaDifference > 25f)
        }

        // morphological closing (3x3, radius 1) - less aggressive than 1.0's 5x5
        val closed = fg.copyOf()
        for (y in 0 until rh) for (x in 0 until rw) {
            val i = y * rw + x
            if (fg[i]) { closed[i] = true; continue }
            var any = false
            for (dy in -1..1) for (dx in -1..1) {
                val nx = x + dx; val ny = y + dy
                if (nx in 0 until rw && ny in 0 until rh && fg[ny * rw + nx]) any = true
            }
            if (any) closed[i] = true
        }
        for (y in 0 until rh) for (x in 0 until rw) {
            val i = y * rw + x
            if (!closed[i]) { fg[i] = false; continue }
            var all = true
            for (dy in -1..1) for (dx in -1..1) {
                val nx = x + dx; val ny = y + dy
                if (nx in 0 until rw && ny in 0 until rh && !closed[ny * rw + nx]) all = false
            }
            fg[i] = all
        }

        val foregroundPixels = fg.count { it }
        val foregroundTouchesBoundary =
            (0 until rw).any { x -> fg[x] || fg[(rh - 1) * rw + x] } ||
                (0 until rh).any { y -> fg[y * rw] || fg[y * rw + rw - 1] }
        if (foregroundPixels < 50) {
            return CountResult(
                count = 0,
                marks = emptyList(),
                backgroundUncertain = true,
                possibleOverlap = false,
                boundaryUncertain = foregroundTouchesBoundary
            )
        }

        // connected components
        val labels = labelComponents(fg, rw, rh)
        val nComp = labels.maxOrNull()?.plus(1) ?: 0
        val compArea = IntArray(nComp)
        val sumX = DoubleArray(nComp)
        val sumY = DoubleArray(nComp)
        val componentTouchesBoundary = BooleanArray(nComp)
        for (i in fg.indices) {
            if (!fg[i]) continue
            val component = labels[i]
            val x = i % rw
            val y = i / rw
            compArea[component]++
            sumX[component] += x
            sumY[component] += y
            if (x <= 1 || x >= rw - 2 || y <= 1 || y >= rh - 2) {
                componentTouchesBoundary[component] = true
            }
        }
        val minArea = max(25, foregroundPixels / 2500)
        val candidateComps = (0 until nComp).filter {
            compArea[it] >= minArea && !componentTouchesBoundary[it]
        }
        val typicalArea = candidateComps.map { compArea[it] }.sorted()
            .getOrNull(candidateComps.size / 2)
        val comps = if (typicalArea == null) {
            emptyList()
        } else {
            candidateComps.filter { compArea[it] >= typicalArea * 0.25f }
        }
        if (comps.isEmpty()) {
            return CountResult(
                count = 0,
                marks = emptyList(),
                backgroundUncertain = true,
                possibleOverlap = false,
                boundaryUncertain = foregroundTouchesBoundary
            )
        }

        // chamfer distance transform (3-4-5, x3) for radius estimate
        val dt = chamferDt(fg, rw, rh)

        // pixel-mass reconciliation anchored on the smallest components
        val areas = comps.map { compArea[it].toDouble() }.toDoubleArray()
        val sortedAreas = areas.sorted()
        val anchor = if (areas.isNotEmpty()) sortedAreas[(areas.size * 0.15).toInt().coerceIn(0, areas.size - 1)] else 1.0
        var unit = anchor
        for (iter in 0 until 5) {
            val est = comps.map { max(1.0, compArea[it] / unit) }
            val refined = comps.map { compArea[it].toDouble() / max(1.0, round(compArea[it] / unit)) }
            unit = refined.sorted()[refined.size / 2]
        }

        val peaksByComponent = Array(nComp) { ArrayList<Peak>() }
        for (i in fg.indices) {
            if (!fg[i]) continue
            val value = dt[i]
            if (value < 9) continue
            val x = i % rw
            val y = i / rw
            var isPeak = true
            for (dy in -1..1) {
                val ny = y + dy
                if (!isPeak || ny !in 0 until rh) continue
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx
                    if (nx !in 0 until rw) continue
                    val neighbor = ny * rw + nx
                    if (fg[neighbor] &&
                        (dt[neighbor] > value || (dt[neighbor] == value && neighbor < i))
                    ) {
                        isPeak = false
                        break
                    }
                }
            }
            if (isPeak) peaksByComponent[labels[i]].add(Peak(i, value))
        }

        val peakDistances = peaksByComponent.asSequence()
            .flatMap { it.asSequence() }
            .map { it.distance }
            .sorted()
            .toList()
        val typicalPeakDistance = peakDistances.getOrNull(peakDistances.size / 2)
        val minPeakDistance = (typicalPeakDistance ?: 9) * 0.6f

        var total = 0
        val marks = mutableListOf<PillMark>()
        var massMismatch = false
        val closePeakClusters = BooleanArray(nComp)
        for (ci in comps) {
            val area = compArea[ci].toDouble()
            val massEstimate = max(
                1,
                (area / unit).toInt().let { if (area / unit - it > 0.5) it + 1 else it }
            )
            val peaks = peaksByComponent[ci].sortedByDescending { it.distance }
            val selectedPeaks = ArrayList<Peak>()
            for (peak in peaks) {
                if (peak.distance < minPeakDistance) continue
                val radius = peak.distance / 3f
                val separated = selectedPeaks.all { selected ->
                    val selectedRadius = selected.distance / 3f
                    val dx = peak.index % rw - selected.index % rw
                    val dy = peak.index / rw - selected.index / rw
                    val separation = max(4f, min(radius, selectedRadius) * 1.2f)
                    dx * dx + dy * dy >= separation * separation
                }
                if (separated) selectedPeaks.add(peak)
            }
            closePeakClusters[ci] = selectedPeaks.indices.any { first ->
                (first + 1 until selectedPeaks.size).any { second ->
                    val a = selectedPeaks[first]
                    val b = selectedPeaks[second]
                    val dx = a.index % rw - b.index % rw
                    val dy = a.index / rw - b.index / rw
                    val smallerRadius = min(a.distance, b.distance) / 3f
                    dx * dx + dy * dy < (smallerRadius * 2.4f) * (smallerRadius * 2.4f)
                }
            }
            // Region area is easily inflated by glare, shadows, and textured trays.
            // Use one count per detected center; treat disagreement with area as uncertainty.
            val n = max(1, selectedPeaks.size)
            total += n
            if (massEstimate != n) massMismatch = true
            if (selectedPeaks.isNotEmpty()) {
                selectedPeaks.forEach { peak ->
                    val radius = peak.distance / 3f
                    marks.add(
                        PillMark(
                            centerX = (peak.index % rw + left).toFloat() / w,
                            centerY = (peak.index / rw + top).toFloat() / h,
                            radius = radius / w
                        )
                    )
                }
            } else {
                val cx = (sumX[ci] / area + left) / w
                val cy = (sumY[ci] / area + top) / h
                val radius = sqrt(area / (Math.PI * n)) / w
                marks.add(PillMark(cx.toFloat(), cy.toFloat(), radius.toFloat()))
            }
        }

        val backgroundUncertain = foregroundPixels > fg.size * 0.55
        val possibleOverlap =
            massMismatch ||
                comps.any { closePeakClusters[it] } ||
                foregroundPixels > fg.size * 0.20 ||
                marks.any { it.radius * w < 3f }

        return CountResult(
            count = total,
            marks = marks,
            backgroundUncertain = backgroundUncertain,
            possibleOverlap = possibleOverlap,
            boundaryUncertain = foregroundTouchesBoundary
        )
    }

    // ---- chamfer distance transform (3-4-5, x3) ---------------------------
    private fun chamferDt(mask: BooleanArray, w: Int, h: Int): IntArray {
        val INF = 1 shl 28
        val dt = IntArray(w * h) { if (mask[it]) INF else 0 }
        for (y in 0 until h) {
            val base = y * w
            if (y > 0) {
                val prev = (y - 1) * w
                for (x in 0 until w) {
                    var v = dt[prev + x] + 4
                    if (x > 0) v = min(v, dt[prev + x - 1] + 5)
                    if (x < w - 1) v = min(v, dt[prev + x + 1] + 5) // not in original but harmless
                    if (v < dt[base + x]) dt[base + x] = v
                }
            }
            for (x in 1 until w) {
                val v = dt[base + x - 1] + 3
                if (v < dt[base + x]) dt[base + x] = v
            }
        }
        for (y in h - 1 downTo 0) {
            val base = y * w
            if (y < h - 1) {
                val nxt = (y + 1) * w
                for (x in 0 until w) {
                    var v = dt[nxt + x] + 4
                    if (x > 0) v = min(v, dt[nxt + x - 1] + 5)
                    if (x < w - 1) v = min(v, dt[nxt + x + 1] + 5)
                    if (v < dt[base + x]) dt[base + x] = v
                }
            }
            for (x in w - 2 downTo 0) {
                val v = dt[base + x + 1] + 3
                if (v < dt[base + x]) dt[base + x] = v
            }
        }
        return dt
    }
}
