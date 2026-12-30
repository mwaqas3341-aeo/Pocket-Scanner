package com.pocketscan.app.scan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * All image maths for the scanner: perspective correction (the "flatten the page"
 * step) plus the document filter presets.
 *
 * Everything here is pure Bitmap-in / Bitmap-out and must be called off the main thread.
 */
class DocumentProcessor {

    /**
     * Warp (if needed) → filter → manual adjustments. Returns a NEW bitmap unless
     * nothing changed.
     *
     * The order matters and matches CamScanner: geometry first, then the preset, then
     * the equaliser on top of it. Because the crop happens first, the background around
     * the page is gone before any pixel value is touched.
     */
    fun process(
        src: Bitmap,
        quad: NormQuad?,
        filter: ScanFilter,
        maxDimension: Int = MAX_OUTPUT_DIMENSION,
        adjustments: Adjustments = Adjustments.NONE
    ): Bitmap {
        val warped = if (quad == null || quad.isFull()) src else warp(src, quad, maxDimension)
        val filtered = applyFilter(warped, filter)
        return applyAdjustments(filtered, adjustments)
    }

    /**
     * Brightness / contrast / detail. Brightness and contrast share one lookup table
     * (a per-pixel multiply-add); detail is an unsharp mask, i.e. the pixel minus a
     * 3×3 average of its neighbourhood, added back with the chosen strength.
     */
    fun applyAdjustments(src: Bitmap, adjustments: Adjustments): Bitmap {
        val adj = adjustments.clamped()
        if (adj.isIdentity) return src

        val w = src.width
        val h = src.height
        if (w < 3 || h < 3) return src

        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        if (adj.brightness != 0 || adj.contrast != 0) {
            val gain = 1f + adj.contrast / 100f
            val lift = adj.brightness * 1.28f
            val lut = IntArray(256) { v ->
                ((v - 128f) * gain + 128f + lift).roundToInt().coerceIn(0, 255)
            }
            for (i in pixels.indices) {
                val p = pixels[i]
                val a = (p ushr 24) and 0xFF
                pixels[i] = argb(a, lut[(p shr 16) and 0xFF], lut[(p shr 8) and 0xFF], lut[p and 0xFF])
            }
        }

        if (adj.detail > 0) {
            unsharp(pixels, w, h, adj.detail / 100f * 1.5f)
        }

        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Perspective-corrects the quad region into a straight rectangle.
     * Uses a 4-point homography (Matrix.setPolyToPoly) so keystoned shots come out flat.
     */
    fun warp(src: Bitmap, quad: NormQuad, maxDimension: Int = MAX_OUTPUT_DIMENSION): Bitmap {
        val w = src.width.toFloat()
        val h = src.height.toFloat()

        val srcPts = floatArrayOf(
            quad.tlX * w, quad.tlY * h,
            quad.trX * w, quad.trY * h,
            quad.brX * w, quad.brY * h,
            quad.blX * w, quad.blY * h
        )

        val topWidth = hypot(srcPts[2] - srcPts[0], srcPts[3] - srcPts[1])
        val bottomWidth = hypot(srcPts[6] - srcPts[4], srcPts[7] - srcPts[5])
        val leftHeight = hypot(srcPts[4] - srcPts[0], srcPts[5] - srcPts[1])
        val rightHeight = hypot(srcPts[6] - srcPts[2], srcPts[7] - srcPts[3])

        var outW = max(topWidth, bottomWidth).roundToInt().coerceAtLeast(1)
        var outH = max(leftHeight, rightHeight).roundToInt().coerceAtLeast(1)

        val scale = min(1f, maxDimension.toFloat() / max(outW, outH).toFloat())
        outW = (outW * scale).roundToInt().coerceAtLeast(1)
        outH = (outH * scale).roundToInt().coerceAtLeast(1)

        val dstPts = floatArrayOf(
            0f, 0f,
            outW - 1f, 0f,
            outW - 1f, outH - 1f,
            0f, outH - 1f
        )

        val matrix = Matrix()
        if (!matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)) return src

        val output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        // Fill with white first so any uncovered sliver blends into the page instead of black.
        canvas.drawColor(android.graphics.Color.WHITE)
        canvas.drawBitmap(src, matrix, paint)
        return output
    }

    fun applyFilter(src: Bitmap, filter: ScanFilter): Bitmap {
        if (filter == ScanFilter.ORIGINAL) return src

        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        when (filter) {
            ScanFilter.AUTO -> autoContrast(pixels)
            ScanFilter.LIGHTEN -> lighten(pixels)
            ScanFilter.MAGIC_COLOR -> magicColor(pixels)
            ScanFilter.GRAYSCALE -> grayscale(pixels)
            ScanFilter.B_AND_W -> blackAndWhite(pixels, soft = true)
            ScanFilter.B_AND_W_2 -> blackAndWhite(pixels, soft = false)
            ScanFilter.ORIGINAL -> return src
        }

        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    fun thumbnail(src: Bitmap, maxSize: Int = 480): Bitmap {
        val scale = min(maxSize.toFloat() / src.width, maxSize.toFloat() / src.height)
        if (scale >= 1f) return src
        return Bitmap.createScaledBitmap(
            src,
            (src.width * scale).roundToInt().coerceAtLeast(1),
            (src.height * scale).roundToInt().coerceAtLeast(1),
            true
        )
    }

    /** Downscale so the on-screen preview stays cheap. */
    fun preview(src: Bitmap, maxDimension: Int = 1600): Bitmap {
        val scale = min(1f, maxDimension.toFloat() / max(src.width, src.height))
        if (scale >= 1f) return src
        return Bitmap.createScaledBitmap(
            src,
            (src.width * scale).roundToInt().coerceAtLeast(1),
            (src.height * scale).roundToInt().coerceAtLeast(1),
            true
        )
    }

    fun rotate(src: Bitmap, degrees: Int): Bitmap {
        if (degrees % 360 == 0) return src
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }

    // ---------------------------------------------------------------- filters

    private fun grayscale(pixels: IntArray) {
        for (i in pixels.indices) {
            val p = pixels[i]
            val luma = luma((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF)
            pixels[i] = argb(255, luma, luma, luma)
        }
    }

    /** Per-channel histogram stretch — fixes dull, grey-ish captures. */
    private fun autoContrast(pixels: IntArray) {
        val rHist = IntArray(256)
        val gHist = IntArray(256)
        val bHist = IntArray(256)
        for (p in pixels) {
            rHist[(p shr 16) and 0xFF]++
            gHist[(p shr 8) and 0xFF]++
            bHist[p and 0xFF]++
        }
        val rLut = stretchLut(rHist, pixels.size)
        val gLut = stretchLut(gHist, pixels.size)
        val bLut = stretchLut(bHist, pixels.size)

        for (i in pixels.indices) {
            val p = pixels[i]
            val a = (p ushr 24) and 0xFF
            pixels[i] = argb(a, rLut[(p shr 16) and 0xFF], gLut[(p shr 8) and 0xFF], bLut[p and 0xFF])
        }
    }

    /** Auto contrast + a little punch: the "looks like a real scanner" preset. */
    private fun magicColor(pixels: IntArray) {
        autoContrast(pixels)
        for (i in pixels.indices) {
            val p = pixels[i]
            val a = (p ushr 24) and 0xFF
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val l = luma(r, g, b)
            pixels[i] = argb(
                a,
                saturate(r, l, 1.30f),
                saturate(g, l, 1.30f),
                saturate(b, l, 1.30f)
            )
        }
    }

    /** Brighten without washing out: levels stretch followed by a gamma lift. */
    private fun lighten(pixels: IntArray) {
        autoContrast(pixels)
        val lut = IntArray(256) { v ->
            ((v / 255f).pow(0.78f) * 255f).roundToInt().coerceIn(0, 255)
        }
        for (i in pixels.indices) {
            val p = pixels[i]
            val a = (p ushr 24) and 0xFF
            pixels[i] = argb(a, lut[(p shr 16) and 0xFF], lut[(p shr 8) and 0xFF], lut[p and 0xFF])
        }
    }

    /**
     * Otsu-thresholded black & white.
     *
     * [soft] keeps a narrow transition band so scanned strokes stay smooth; with
     * `soft = false` the image is forced to pure 0/255, which is what CamScanner's
     * "B&W 2" does and why it compresses so well.
     */
    private fun blackAndWhite(pixels: IntArray, soft: Boolean) {
        val gray = IntArray(pixels.size)
        for (i in pixels.indices) {
            val p = pixels[i]
            gray[i] = luma((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF)
        }

        val hist = IntArray(256)
        for (v in gray) hist[v]++
        val total = gray.size

        var sum = 0.0
        for (t in 0..255) sum += t * hist[t].toDouble()

        var sumB = 0.0
        var weightB = 0
        var maxVariance = -1.0
        var threshold = 128

        for (t in 0..255) {
            weightB += hist[t]
            if (weightB == 0) continue
            val weightF = total - weightB
            if (weightF == 0) break
            sumB += t * hist[t].toDouble()
            val meanB = sumB / weightB
            val meanF = (sum - sumB) / weightF
            val between = weightB.toDouble() * weightF * (meanB - meanF) * (meanB - meanF)
            if (between > maxVariance) {
                maxVariance = between
                threshold = t
            }
        }

        val lowCut = if (soft) max(0f, threshold * 0.85f) else threshold.toFloat()
        val highCut = if (soft) min(255f, max(lowCut + 1f, threshold * 1.15f)) else threshold + 1f

        for (i in pixels.indices) {
            val v = gray[i]
            val out = when {
                v <= lowCut -> 0
                v >= highCut -> 255
                else -> (((v - lowCut) / (highCut - lowCut)) * 255f).roundToInt().coerceIn(0, 255)
            }
            pixels[i] = argb(255, out, out, out)
        }
    }

    /** 3×3 unsharp mask, clamped. Reads from a copy so the pass is order-independent. */
    private fun unsharp(pixels: IntArray, w: Int, h: Int, amount: Float) {
        val src = pixels.copyOf()
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val i = row + x
                val p = src[i]
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (dy in -1..1) {
                    val base = i + dy * w
                    for (dx in -1..1) {
                        val q = src[base + dx]
                        rSum += (q shr 16) and 0xFF
                        gSum += (q shr 8) and 0xFF
                        bSum += q and 0xFF
                    }
                }
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val outR = (r + amount * (r - rSum / 9f)).roundToInt().coerceIn(0, 255)
                val outG = (g + amount * (g - gSum / 9f)).roundToInt().coerceIn(0, 255)
                val outB = (b + amount * (b - bSum / 9f)).roundToInt().coerceIn(0, 255)
                pixels[i] = argb((p ushr 24) and 0xFF, outR, outG, outB)
            }
        }
    }

    // ------------------------------------------------------------------ utils

    private fun stretchLut(hist: IntArray, total: Int): IntArray {
        var low = 0
        var high = 255
        var acc = 0
        val lowTarget = (total * 0.005f).toInt()
        for (i in 0..255) {
            acc += hist[i]
            if (acc >= lowTarget) {
                low = i
                break
            }
        }
        acc = 0
        val highTarget = (total * 0.995f).toInt()
        for (i in 0..255) {
            acc += hist[i]
            if (acc >= highTarget) {
                high = i
                break
            }
        }
        if (high - low < 16) {
            low = 0
            high = 255
        }
        val range = (high - low).toFloat()
        return IntArray(256) { i ->
            (((i - low) / range) * 255f).roundToInt().coerceIn(0, 255)
        }
    }

    private fun luma(r: Int, g: Int, b: Int): Int =
        (0.299f * r + 0.587f * g + 0.114f * b).roundToInt().coerceIn(0, 255)

    private fun saturate(channel: Int, luma: Int, amount: Float): Int =
        (luma + (channel - luma) * amount).roundToInt().coerceIn(0, 255)

    private fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        (a shl 24) or (r shl 16) or (g shl 8) or b

    companion object {
        const val MAX_OUTPUT_DIMENSION = 2600
    }
}
