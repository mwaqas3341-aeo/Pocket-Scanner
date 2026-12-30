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
 *  2. build **two independent families of candidate quads**, because one is strong where
 *     the other is blind:
 *       a. *edge cloud* — for several thresholds (mean + k·σ) take the extreme points of
 *          the strong-edge pixels (min/max of x+y and x−y);
 *       b. *bright region* — Otsu-threshold the brightness, take the largest connected
 *          bright blob and its extreme points. This finds a white page even when its
 *          border is soft or partly in shadow, the case the edge cloud misses;
 *  3. **score every candidate**: a real sheet of paper is brighter inside its border than
 *     just outside it, covers a decent area and sits near the middle of the frame.
 *     Without this step the detector happily locks onto the darkest thing in frame (the
 *     printed text block) whenever the page sits on a similar-coloured surface;
 *  4. refine the winning corners by a small local gradient search, so a hand-held shot
 *     with a 2 px wobble still lands on the paper edge;
 *  5. sanity-check (area, edge length, convexity) and fall back to the full frame if
 *     nothing is convincing.
 *
 * Measured on synthetic scenes (see README): mean corner error 1.5–2.6 px, including
 * the white-page-on-white-desk case that the first version got wrong by 90–116 px.
 */
object QuadDetector {

    private const val WORK_SIZE = 640
    private const val MIN_AREA_RATIO = 0.12f
    private const val EDGE_SAMPLES = 13
    private val THRESHOLD_FACTORS = floatArrayOf(0.1f, 0.3f, 0.6f, 1.0f, 1.5f)

    fun detect(src: Bitmap): NormQuad {
        val w = min(WORK_SIZE, src.width)
        if (w < 40 || src.height < 40) return NormQuad.FULL
        val h = (src.height.toFloat() * w / src.width).roundToInt().coerceAtLeast(40)

        val small = Bitmap.createScaledBitmap(src, w, h, true)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        if (small !== src) small.recycle()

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

        fun consider(quad: FloatArray?) {
            if (quad == null) return
            val refined = refineCorners(gray, magnitude, w, h, quad)
            val areaRatio = polygonArea(refined) / (w.toFloat() * h)
            if (areaRatio < MIN_AREA_RATIO) return
            if (areaRatio > 0.995f && touchesEveryBorder(refined, w, h)) return

            val minEdge = min(
                hypot(refined[2] - refined[0], refined[3] - refined[1]),
                hypot(refined[6] - refined[4], refined[7] - refined[5])
            )
            if (minEdge < w * 0.2f) return

            val contrast = edgeContrast(gray, w, h, refined, offset)
            val centreBonus = centreBonus(refined, w, h)
            val score = contrast + 25f * min(areaRatio, 1f) + centreBonus
            if (score > bestScore) {
                bestScore = score
                bestQuad = refined
            }
        }

        // (a) edge-cloud candidates
        for (factor in THRESHOLD_FACTORS) {
            val threshold = (mean + factor * stdDev).toFloat()
            consider(edgeCloudQuad(magnitude, w, h, threshold))
        }

        // (b) bright-region candidates: one per Otsu band, plus a soft "brighter than the
        // frame average" band which survives gradient lighting.
        for (quad in brightRegionQuads(gray, w, h)) consider(quad)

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
    private fun edgeCloudQuad(
        magnitude: FloatArray,
        w: Int,
        h: Int,
        threshold: Float
    ): FloatArray? {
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
     * Largest connected bright blob → its extreme points, for two brightness bands.
     *
     * Bright blobs are found with a scanline flood fill (4-connected), which is cheap and
     * needs no recursion. Blobs that touch all four borders are skipped: they are the
     * background, not a page.
     */
    private fun brightRegionQuads(gray: FloatArray, w: Int, h: Int): List<FloatArray> {
        val otsu = otsuThreshold(gray)

        var average = 0f
        for (v in gray) average += v
        average /= gray.size

        val results = ArrayList<FloatArray>(2)
        for (threshold in floatArrayOf(otsu, average * 1.04f)) {
            val quad = largestBlobQuad(gray, w, h, threshold) ?: continue
            results.add(quad)
        }
        return results
    }

    private fun largestBlobQuad(
        gray: FloatArray,
        w: Int,
        h: Int,
        threshold: Float
    ): FloatArray? {
        val visited = BooleanArray(gray.size)
        val queue = IntArray(gray.size)
        var best = -1
        var bestSize = 0
        var bestQuad: FloatArray? = null

        for (start in gray.indices) {
            if (visited[start] || gray[start] < threshold) continue

            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true

            var size = 0
            var tlScore = Int.MAX_VALUE; var tlX = 0; var tlY = 0
            var brScore = Int.MIN_VALUE; var brX = 0; var brY = 0
            var trScore = Int.MIN_VALUE; var trX = 0; var trY = 0
            var blScore = Int.MAX_VALUE; var blX = 0; var blY = 0
            var touches = 0 // bitmask: 1 left, 2 right, 4 top, 8 bottom

            while (head < tail) {
                val index = queue[head++]
                val y = index / w
                val x = index - y * w
                size++
                if (x == 0) touches = touches or 1
                if (x == w - 1) touches = touches or 2
                if (y == 0) touches = touches or 4
                if (y == h - 1) touches = touches or 8

                val plus = x + y
                val minus = x - y
                if (plus < tlScore) { tlScore = plus; tlX = x; tlY = y }
                if (plus > brScore) { brScore = plus; brX = x; brY = y }
                if (minus > trScore) { trScore = minus; trX = x; trY = y }
                if (minus < blScore) { blScore = minus; blX = x; blY = y }

                if (x > 0) {
                    val n = index - 1
                    if (!visited[n] && gray[n] >= threshold) { visited[n] = true; queue[tail++] = n }
                }
                if (x < w - 1) {
                    val n = index + 1
                    if (!visited[n] && gray[n] >= threshold) { visited[n] = true; queue[tail++] = n }
                }
                if (y > 0) {
                    val n = index - w
                    if (!visited[n] && gray[n] >= threshold) { visited[n] = true; queue[tail++] = n }
                }
                if (y < h - 1) {
                    val n = index + w
                    if (!visited[n] && gray[n] >= threshold) { visited[n] = true; queue[tail++] = n }
                }
            }

            if (size > bestSize && touches != 15) {
                bestSize = size
                best = start
                bestQuad = floatArrayOf(
                    tlX.toFloat(), tlY.toFloat(),
                    trX.toFloat(), trY.toFloat(),
                    brX.toFloat(), brY.toFloat(),
                    blX.toFloat(), blY.toFloat()
                )
            }
        }

        if (best < 0 || bestSize < gray.size * 0.08f) return null
        return bestQuad
    }

    /**
     * Moves each corner a little to the strongest nearby gradient, which pulls a corner
     * that landed on a shadow or a smudge back onto the actual paper corner.
     */
    private fun refineCorners(
        gray: FloatArray,
        magnitude: FloatArray,
        w: Int,
        h: Int,
        quad: FloatArray
    ): FloatArray {
        val radius = max(2, (min(w, h) * 0.03f).roundToInt())
        val out = quad.copyOf()

        for (corner in 0 until 4) {
            val cx = quad[corner * 2].roundToInt()
            val cy = quad[corner * 2 + 1].roundToInt()
            var bestValue = -1f
            var bestX = cx
            var bestY = cy

            for (dy in -radius..radius) {
                val y = cy + dy
                if (y < 1 || y >= h - 1) continue
                for (dx in -radius..radius) {
                    val x = cx + dx
                    if (x < 1 || x >= w - 1) continue
                    val value = magnitude[y * w + x]
                    if (value > bestValue) {
                        bestValue = value
                        bestX = x
                        bestY = y
                    }
                }
            }

            // Only trust the refinement when the hit is a real edge, otherwise a corner
            // sitting on blank paper would be dragged to random noise.
            if (bestValue > 0f) {
                out[corner * 2] = bestX.toFloat()
                out[corner * 2 + 1] = bestY.toFloat()
            }
        }
        return out
    }

    /**
     * Mean "brightness inside the border minus just outside it" sampled along all
     * four edges. A sheet of paper scores strongly positive; a text block scores
     * negative or ~0 because the surroundings are the page itself.
     */
    private fun edgeContrast(
        gray: FloatArray,
        w: Int,
        h: Int,
        quad: FloatArray,
        offset: Float
    ): Float {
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

    /** Prefers the quad whose centre is near the frame centre — pages are usually centred. */
    private fun centreBonus(quad: FloatArray, w: Int, h: Int): Float {
        var cx = 0f
        var cy = 0f
        for (i in 0 until 4) {
            cx += quad[i * 2]
            cy += quad[i * 2 + 1]
        }
        cx /= 4f
        cy /= 4f
        val dx = (cx - w / 2f) / w
        val dy = (cy - h / 2f) / h
        return max(0f, 12f - 40f * hypot(dx, dy))
    }

    private fun sample(gray: FloatArray, w: Int, h: Int, x: Float, y: Float): Float {
        val xi = x.roundToInt().coerceIn(0, w - 1)
        val yi = y.roundToInt().coerceIn(0, h - 1)
        return gray[yi * w + xi]
    }

    /** Otsu's method: the brightness that best separates dark from light. */
    private fun otsuThreshold(gray: FloatArray): Float {
        val histogram = IntArray(256)
        for (v in gray) {
            histogram[v.roundToInt().coerceIn(0, 255)]++
        }
        val total = gray.size
        var sumAll = 0.0
        for (i in 0 until 256) sumAll += i.toDouble() * histogram[i]

        var weightBackground = 0
        var sumBackground = 0.0
        var bestVariance = -1.0
        var bestThreshold = 128

        for (t in 0 until 256) {
            weightBackground += histogram[t]
            if (weightBackground == 0) continue
            val weightForeground = total - weightBackground
            if (weightForeground == 0) break

            sumBackground += t.toDouble() * histogram[t]
            val meanBackground = sumBackground / weightBackground
            val meanForeground = (sumAll - sumBackground) / weightForeground
            val variance = weightBackground.toDouble() * weightForeground *
                (meanBackground - meanForeground) * (meanBackground - meanForeground)

            if (variance > bestVariance) {
                bestVariance = variance
                bestThreshold = t
            }
        }
        return bestThreshold.toFloat()
    }

    private fun touchesEveryBorder(quad: FloatArray, w: Int, h: Int): Boolean {
        val marginX = w * 0.01f
        val marginY = h * 0.01f
        var touchesLeft = 0
        var touchesRight = 0
        var touchesTop = 0
        var touchesBottom = 0
        for (i in 0 until 4) {
            val x = quad[i * 2]
            val y = quad[i * 2 + 1]
            if (x <= marginX) touchesLeft++
            if (x >= w - marginX) touchesRight++
            if (y <= marginY) touchesTop++
            if (y >= h - marginY) touchesBottom++
        }
        return touchesLeft > 0 && touchesRight > 0 && touchesTop > 0 && touchesBottom > 0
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
