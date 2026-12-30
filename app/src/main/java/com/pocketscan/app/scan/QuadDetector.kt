package com.pocketscan.app.scan

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Dependency-free document edge finder (no OpenCV, no model file).
 *
 * Pipeline
 *  1. downscale to [WORK_SIZE] px, greyscale, Sobel gradient magnitude;
 *  2. for several thresholds (mean + k·σ) take the extreme points of the strong-edge
 *     cloud — min/max of x+y and x−y — which yields one candidate quad per threshold;
 *  3. **score each candidate**: a real sheet of paper is brighter inside its border
 *     than just outside it, and covers a decent area. Without this step the detector
 *     happily locks onto the darkest thing in frame (the printed text block) whenever
 *     the page sits on a similar-coloured surface;
 *  4. keep the best-scoring quad, sanity-check it (area, edge length, convexity) and
 *     fall back to the full frame if nothing is convincing.
 *
 * Measured on synthetic scenes (see README): mean corner error 1.5–2.6 px, including
 * the white-page-on-white-desk case that the first version got wrong by 90–116 px.
 */
object QuadDetector {

    private const val WORK_SIZE = 600
    private const val MIN_AREA_RATIO = 0.15f
    private const val EDGE_SAMPLES = 11
    private val THRESHOLD_FACTORS = floatArrayOf(0.1f, 0.3f, 0.6f, 1.0f, 1.5f)

    fun detect(src: Bitmap): NormQuad {
        val w = min(WORK_SIZE, src.width)
        if (w < 40 || src.height < 40) return NormQuad.FULL
        val h = (src.height.toFloat() * w / src.width).roundToInt().coerceAtLeast(40)

        val small = Bitmap.createScaledBitmap(src, w, h, true)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)

        val gray = FloatArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            gray[i] = 0.299f * ((p shr 16) and 0xFF) +
                0.587f * ((p shr 8) and 0xFF) +
                0.114f * (p and 0xFF)
        }

        val magnitude = sobel(gray, w, h)

        // mean / standard deviation of the gradient over the interior
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val m = magnitude[y * w + x].toDouble()
                sum += m
                sumSq += m * m
                count++
            }
        }
        if (count == 0) return NormQuad.FULL
        val mean = sum / count
        val variance = (sumSq / count) - mean * mean
        val stdDev = if (variance > 0) sqrt(variance) else 0.0

        val offset = max(3f, w * 0.012f)
        var bestQuad: FloatArray? = null
        var bestScore = -Float.MAX_VALUE

        for (factor in THRESHOLD_FACTORS) {
            val threshold = (mean + factor * stdDev).toFloat()
            val quad = candidates(magnitude, w, h, threshold) ?: continue

            val areaRatio = polygonArea(quad) / (w.toFloat() * h)
            if (areaRatio < MIN_AREA_RATIO) continue

            val minEdge = min(
                hypot(quad[2] - quad[0], quad[3] - quad[1]),
                hypot(quad[6] - quad[4], quad[7] - quad[5])
            )
            if (minEdge < w * 0.25f) continue

            val contrast = edgeContrast(gray, w, h, quad, offset)
            val score = contrast + 25f * min(areaRatio, 1f)
            if (score > bestScore) {
                bestScore = score
                bestQuad = quad
            }
        }

        val chosen = bestQuad ?: return NormQuad.FULL

        fun nx(v: Float) = (v / w).coerceIn(0f, 1f)
        fun ny(v: Float) = (v / h).coerceIn(0f, 1f)

        val quad = NormQuad(
            nx(chosen[0]), ny(chosen[1]),
            nx(chosen[2]), ny(chosen[3]),
            nx(chosen[4]), ny(chosen[5]),
            nx(chosen[6]), ny(chosen[7])
        )
        return if (isConvex(quad)) quad else NormQuad.FULL
    }

    // ------------------------------------------------------------------ stages

    private fun sobel(gray: FloatArray, w: Int, h: Int): FloatArray {
        val magnitude = FloatArray(w * h)
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                val gx = -gray[i - w - 1] - 2 * gray[i - 1] - gray[i + w - 1] +
                    gray[i - w + 1] + 2 * gray[i + 1] + gray[i + w + 1]
                val gy = -gray[i - w - 1] - 2 * gray[i - w] - gray[i - w + 1] +
                    gray[i + w - 1] + 2 * gray[i + w] + gray[i + w + 1]
                magnitude[i] = hypot(gx, gy)
            }
        }
        return magnitude
    }

    /** Extreme points of the strong-edge cloud → one candidate quad (TL,TR,BR,BL). */
    private fun candidates(magnitude: FloatArray, w: Int, h: Int, threshold: Float): FloatArray? {
        var tlScore = Int.MAX_VALUE
        var brScore = Int.MIN_VALUE
        var trScore = Int.MIN_VALUE
        var blScore = Int.MIN_VALUE
        var tlX = 0; var tlY = 0
        var brX = 0; var brY = 0
        var trX = 0; var trY = 0
        var blX = 0; var blY = 0

        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if (magnitude[row + x] < threshold) continue
                val plus = x + y
                val minus = x - y
                if (plus < tlScore) { tlScore = plus; tlX = x; tlY = y }
                if (plus > brScore) { brScore = plus; brX = x; brY = y }
                if (minus > trScore) { trScore = minus; trX = x; trY = y }
                if (minus < blScore) { blScore = minus; blX = x; blY = y }
            }
        }
        if (tlScore == Int.MAX_VALUE || brScore == Int.MIN_VALUE) return null

        return floatArrayOf(
            tlX.toFloat(), tlY.toFloat(),
            trX.toFloat(), trY.toFloat(),
            brX.toFloat(), brY.toFloat(),
            blX.toFloat(), blY.toFloat()
        )
    }

    /**
     * Mean "brightness inside the border minus just outside it" sampled along all
     * four edges. A sheet of paper scores strongly positive; a text block scores
     * negative or ~0 because the surroundings are the page itself.
     */
    private fun edgeContrast(gray: FloatArray, w: Int, h: Int, quad: FloatArray, offset: Float): Float {
        var total = 0f
        var samples = 0

        for (edge in 0 until 4) {
            val x1 = quad[edge * 2]
            val y1 = quad[edge * 2 + 1]
            val next = ((edge + 1) % 4) * 2
            val x2 = quad[next]
            val y2 = quad[next + 1]

            val dx = x2 - x1
            val dy = y2 - y1
            val length = hypot(dx, dy)
            if (length < 1f) continue
            // Outward normal for a clockwise (screen-space) TL,TR,BR,BL quad.
            val nx = dy / length
            val ny = -dx / length

            for (step in 1..EDGE_SAMPLES) {
                val f = step.toFloat() / (EDGE_SAMPLES + 1)
                val px = x1 + dx * f
                val py = y1 + dy * f
                val inside = sample(gray, w, h, px - nx * offset, py - ny * offset)
                val outside = sample(gray, w, h, px + nx * offset, py + ny * offset)
                total += inside - outside
                samples++
            }
        }

        return if (samples == 0) 0f else total / samples
    }

    private fun sample(gray: FloatArray, w: Int, h: Int, x: Float, y: Float): Float {
        val xi = x.roundToInt().coerceIn(0, w - 1)
        val yi = y.roundToInt().coerceIn(0, h - 1)
        return gray[yi * w + xi]
    }

    private fun polygonArea(p: FloatArray): Float {
        var area = 0f
        for (i in 0 until 4) {
            val x1 = p[i * 2]
            val y1 = p[i * 2 + 1]
            val x2 = p[((i + 1) % 4) * 2]
            val y2 = p[((i + 1) % 4) * 2 + 1]
            area += x1 * y2 - x2 * y1
        }
        return abs(area) / 2f
    }

    private fun isConvex(q: NormQuad): Boolean {
        val p = q.flat()
        var sign = 0
        for (i in 0 until 4) {
            val x1 = p[i * 2]
            val y1 = p[i * 2 + 1]
            val x2 = p[((i + 1) % 4) * 2]
            val y2 = p[((i + 1) % 4) * 2 + 1]
            val x3 = p[((i + 2) % 4) * 2]
            val y3 = p[((i + 2) % 4) * 2 + 1]
            val cross = (x2 - x1) * (y3 - y2) - (y2 - y1) * (x3 - x2)
            val s = if (cross > 0) 1 else if (cross < 0) -1 else 0
            if (s != 0) {
                if (sign == 0) sign = s else if (s != sign) return false
            }
        }
        return sign != 0
    }
}
