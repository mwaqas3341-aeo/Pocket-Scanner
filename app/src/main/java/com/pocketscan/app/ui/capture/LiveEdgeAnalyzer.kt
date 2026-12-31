package com.pocketscan.app.ui.capture

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.pocketscan.app.scan.NormQuad
import com.pocketscan.app.scan.QuadDetector

/**
 * Finds the sheet of paper in the live viewfinder and hands the outline back to the UI.
 *
 * Runs on the same single analysis thread the auto-shutter uses, at roughly four frames a
 * second — a guide box does not need to be smooth, and running the detector on every frame
 * would heat the phone for no benefit.
 *
 * The quad comes back **already rotated into the orientation the user is looking at**, and the
 * frame's aspect ratio comes with it, because a box drawn in the wrong space is worse than no
 * box at all.
 */
class LiveEdgeAnalyzer(
    private val onQuad: (quad: NormQuad?, aspect: Float) -> Unit
) : ImageAnalysis.Analyzer {

    private val detector = QuadDetector()

    @Volatile
    private var lastRunAt = 0L

    override fun analyze(image: ImageProxy) {
        try {
            val now = System.currentTimeMillis()
            if (now - lastRunAt < INTERVAL_MS) return
            lastRunAt = now

            val rotation = image.imageInfo.rotationDegrees
            val bitmap = image.toBitmap()
            val quad = detector.detect(bitmap)
            bitmap.recycle()

            val displayedWidth = if (rotation % 180 == 0) image.width else image.height
            val displayedHeight = if (rotation % 180 == 0) image.height else image.width
            val aspect = if (displayedHeight > 0) {
                displayedWidth.toFloat() / displayedHeight
            } else {
                0f
            }

            val upright = rotate(quad, rotation)
            onQuad(if (upright.isFull()) null else upright, aspect)
        } catch (_: Throwable) {
            // A dropped frame must never take the preview down with it.
            onQuad(null, 0f)
        } finally {
            image.close()
        }
    }

    /**
     * Maps the quad from camera-image space into display space.
     *
     * Each corner moves by the same formula; what changes is *which* corner ends up being the
     * top-left one, because the whole picture is what gets rotated.
     */
    private fun rotate(quad: NormQuad, degrees: Int): NormQuad {
        fun px(x: Float, y: Float, deg: Int): Pair<Float, Float> = when (deg) {
            90 -> (1f - y) to x
            180 -> (1f - x) to (1f - y)
            270 -> y to (1f - x)
            else -> x to y
        }

        val tl = px(quad.tlX, quad.tlY, degrees)
        val tr = px(quad.trX, quad.trY, degrees)
        val br = px(quad.brX, quad.brY, degrees)
        val bl = px(quad.blX, quad.blY, degrees)

        // Which of the four lands top-left after the rotation.
        val (leftTop, rightTop, rightBottom, leftBottom) = when (degrees) {
            90 -> listOf(bl, tl, tr, br)
            180 -> listOf(br, bl, tl, tr)
            270 -> listOf(tr, br, bl, tl)
            else -> listOf(tl, tr, br, bl)
        }

        return NormQuad(
            tlX = leftTop.first, tlY = leftTop.second,
            trX = rightTop.first, trY = rightTop.second,
            brX = rightBottom.first, brY = rightBottom.second,
            blX = leftBottom.first, blY = leftBottom.second
        )
    }

    private companion object {
        const val INTERVAL_MS = 240L
    }
}
