package com.pocketscan.app.scan

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Lightweight, dependency-free document edge finder (no OpenCV needed).
 *
 * Pipeline: downscale -> greyscale -> Sobel magnitude -> keep strong edges ->
 * pick the extreme corners of that edge cloud (min/max of x+y and x-y) ->
 * sanity-check the result and fall back to the full frame.
 *
 * It is not as robust as a learned model, but it nails the common case
 * (a page on a contrasting desk) and the user can always drag the handles.
 */
object QuadDetector {

    private const val WORK_SIZE = 600
    private const val MIN_AREA_RATIO = 0.15f

    fun detect(src: Bitmap): NormQuad {
        val w = min(WORK_SIZE, src.width)
        if (w < 40) return NormQuad.FULL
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

        val magnitude = FloatArray(w * h)
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                val gx = -gray[i - w - 1] - 2 * gray[i - 1] - gray[i + w - 1] +
                    gray[i - w + 1] + 2 * gray[i + 1] + gray[i + w + 1]
                val gy = -gray[i - w - 1] - 2 * gray[i - w] - gray[i - w + 1] +
                    gray[i + w - 1] + 2 * gray[i + w] + gray[i + w + 1]
                val m = hypot(gx, gy)
                magnitude[i] = m
                sum += m
                sumSq += m.toDouble() * m
                count++
            }
        }
        if (count == 0) return NormQuad.FULL

        val mean = sum / count
        val variance = (sumSq / count) - mean * mean
        val stdDev = if (variance > 0) kotlin.math.sqrt(variance) else 0.0
        val threshold = (mean + stdDev).toFloat()

        var tlX = Int.MAX_VALUE; var tlY = Int.MAX_VALUE; var tlScore = Int.MAX_VALUE
        var brX = Int.MIN_VALUE; var brY = Int.MIN_VALUE; var brScore = Int.MIN_VALUE
        var trX = Int.MIN_VALUE; var trY = Int.MIN_VALUE; var trScore = Int.MIN_VALUE
        var blX = Int.MIN_VALUE; var blY = Int.MIN_VALUE; var blScore = Int.MIN_VALUE

        for (y in 0 until h) {
            for (x in 0 until w) {
                if (magnitude[y * w + x] < threshold) continue
                val plus = x + y
                val minus = x - y
                if (plus < tlScore) { tlScore = plus; tlX = x; tlY = y }
                if (plus > brScore) { brScore = plus; brX = x; brY = y }
                if (minus > trScore) { trScore = minus; trX = x; trY = y }
                if (minus < blScore) { blScore = minus; blX = x; blY = y }
            }
        }

        if (tlScore == Int.MAX_VALUE || brScore == Int.MIN_VALUE) return NormQuad.FULL

        val area = polygonArea(
            floatArrayOf(tlX.toFloat(), tlY.toFloat(), trX.toFloat(), trY.toFloat(),
                brX.toFloat(), brY.toFloat(), blX.toFloat(), blY.toFloat())
        )
        val frameArea = w.toFloat() * h
        if (area < frameArea * MIN_AREA_RATIO) return NormQuad.FULL

        // Every edge must be reasonably long, otherwise the "quad" is a sliver.
        val minEdge = min(
            hypot((trX - tlX).toFloat(), (trY - tlY).toFloat()),
            hypot((brX - blX).toFloat(), (brY - blY).toFloat())
        )
        if (minEdge < w * 0.25f) return NormQuad.FULL

        fun nx(v: Int) = (v.toFloat() / w).coerceIn(0f, 1f)
        fun ny(v: Int) = (v.toFloat() / h).coerceIn(0f, 1f)

        val quad = NormQuad(
            nx(tlX), ny(tlY),
            nx(trX), ny(trY),
            nx(brX), ny(brY),
            nx(blX), ny(blY)
        )

        // Reject wildly non-convex results.
        return if (isConvex(quad)) quad else NormQuad.FULL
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
            val x1 = p[(i * 2)]
            val y1 = p[(i * 2 + 1)]
            val x2 = p[((i + 1) % 4) * 2]
            val y2 = p[((i + 1) % 4) * 2 + 1]
            val x3 = p[(((i + 2) % 4) * 2)]
            val y3 = p[(((i + 2) % 4) * 2 + 1)]
            val cross = (x2 - x1) * (y3 - y2) - (y2 - y1) * (x3 - x2)
            val s = if (cross > 0) 1 else if (cross < 0) -1 else 0
            if (s != 0) {
                if (sign == 0) sign = s else if (s != sign) return false
            }
        }
        return sign != 0
    }

    /** Area as a fraction of the frame, handy for tests / heuristics. */
    fun areaRatio(q: NormQuad): Float = polygonArea(q.flat())
}
