package com.pocketscan.app.stamp

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max

/**
 * Turns a photo of a stamp or a signature into a clean mark with a **transparent background**
 * — the "cut out the paper" step, done with plain Kotlin on pixel arrays (no OpenCV).
 *
 * How it works:
 * 1. The background is measured, not assumed to be white: the average colour of the border
 *    ring of the photo is taken as "the paper", so a signature shot on a beige envelope or a
 *    grey desk still works.
 * 2. Every pixel is compared with that colour. Pixels close to it become fully transparent,
 *    pixels far from it stay fully opaque, and the range in between fades softly so letters
 *    keep smooth edges instead of turning into stairsteps.
 * 3. Signatures get a second, luminance-based test as well (ink is usually *darker*), and
 *    stamps get a saturation test (rubber-stamp ink is usually *more colourful*), so faded
 *    grey ink and light red ink both survive.
 * 4. The transparent border is trimmed away, so the mark sits exactly where it is dropped.
 */
object StampPreparer {

    /** Input photos are shrunk to this before processing — plenty for a stamp on a page. */
    private const val MAX_SOURCE_DIMENSION = 1600

    fun prepare(source: Bitmap, kind: StampKind): Bitmap {
        val scaled = scaleDown(source, MAX_SOURCE_DIMENSION)
        val width = scaled.width
        val height = scaled.height
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        if (scaled !== source) scaled.recycle()

        val background = measureBackground(pixels, width, height)
        val bgLuma = luma(background[0], background[1], background[2])

        val (low, high) = when (kind) {
            StampKind.STAMP -> 34 to 96
            StampKind.SIGNATURE -> 30 to 88
            // A logo is usually flat artwork on a white sheet: a slightly tighter band than a
            // rubber stamp keeps a pale background out while the artwork stays solid.
            StampKind.LOGO -> 30 to 92
        }

        for (index in pixels.indices) {
            val color = pixels[index]
            val r = (color shr 16) and 0xFF
            val g = (color shr 8) and 0xFF
            val b = color and 0xFF

            val distance = max(
                max(abs(r - background[0]), abs(g - background[1])),
                abs(b - background[2])
            )
            var alpha = ramp(distance, low, high)

            when (kind) {
                StampKind.SIGNATURE -> {
                    // Ink is darker than the paper it sits on.
                    val dark = bgLuma - luma(r, g, b)
                    alpha = max(alpha, ramp(dark.toInt(), 18, 70))
                }

                StampKind.STAMP, StampKind.LOGO -> {
                    // Stamp ink and logo artwork are *colour*: keep saturated pixels even when
                    // they are light (a faded red seal is closer to white than to a dark line).
                    val saturation = max(r, max(g, b)) - minOf(r, minOf(g, b))
                    alpha = max(alpha, ramp(saturation, 26, 84))
                }
            }

            pixels[index] = (alpha shl 24) or (color and 0x00FFFFFF)
        }

        val trimmed = trimTransparent(pixels, width, height)
        return trimmed ?: Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    }

    /** One 0..255 step of the fade: 0 below [low], 255 above [high], linear in between. */
    private fun ramp(value: Int, low: Int, high: Int): Int {
        if (value <= low) return 0
        if (value >= high) return 255
        return ((value - low).toFloat() / (high - low) * 255f).toInt().coerceIn(0, 255)
    }

    private fun luma(r: Int, g: Int, b: Int): Int = (r * 299 + g * 587 + b * 114) / 1000

    /**
     * Average colour of the outer ring. Two pixels thick, so a single dark border line
     * doesn't fool it.
     */
    private fun measureBackground(pixels: IntArray, width: Int, height: Int): IntArray {
        var r = 0L
        var g = 0L
        var b = 0L
        var count = 0L

        fun add(x: Int, y: Int) {
            val color = pixels[y * width + x]
            r += (color shr 16) and 0xFF
            g += (color shr 8) and 0xFF
            b += color and 0xFF
            count++
        }

        val ring = 2
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (x < ring || y < ring || x >= width - ring || y >= height - ring) add(x, y)
            }
        }
        if (count == 0L) return intArrayOf(255, 255, 255)
        return intArrayOf((r / count).toInt(), (g / count).toInt(), (b / count).toInt())
    }

    /** Cuts the fully transparent margin away; null when nothing visible is left. */
    private fun trimTransparent(pixels: IntArray, width: Int, height: Int): Bitmap? {
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        val threshold = 16

        for (y in 0 until height) {
            for (x in 0 until width) {
                val alpha = (pixels[y * width + x] ushr 24) and 0xFF
                if (alpha < threshold) continue
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                if (y > bottom) bottom = y
            }
        }
        if (right < 0 || bottom < 0) return null

        val pad = 4
        left = (left - pad).coerceAtLeast(0)
        top = (top - pad).coerceAtLeast(0)
        right = (right + pad).coerceAtMost(width - 1)
        bottom = (bottom + pad).coerceAtMost(height - 1)

        val outWidth = right - left + 1
        val outHeight = bottom - top + 1
        val out = IntArray(outWidth * outHeight)
        for (y in 0 until outHeight) {
            System.arraycopy(
                pixels,
                (top + y) * width + left,
                out,
                y * outWidth,
                outWidth
            )
        }
        return Bitmap.createBitmap(out, outWidth, outHeight, Bitmap.Config.ARGB_8888)
    }

    private fun scaleDown(source: Bitmap, maxDimension: Int): Bitmap {
        val longest = max(source.width, source.height)
        if (longest <= maxDimension) return source
        val factor = maxDimension.toFloat() / longest
        val width = (source.width * factor).toInt().coerceAtLeast(1)
        val height = (source.height * factor).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, width, height, true)
    }

    /** Handy for the UI: does this mark have any visible pixels at all? */
    fun hasInk(bitmap: Bitmap): Boolean {
        val sample = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(sample, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return sample.any { (Color.alpha(it) > 40) }
    }
}
