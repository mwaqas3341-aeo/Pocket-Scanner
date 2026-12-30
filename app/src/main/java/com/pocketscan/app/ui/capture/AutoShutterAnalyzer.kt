package com.pocketscan.app.ui.capture

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import kotlin.math.abs

/**
 * Frame-stability detector for hands-free batch scanning.
 *
 * CameraX hands us YUV frames; we only look at the luma plane (plane 0), which is
 * a cheap greyscale thumbnail already:
 *
 *  * mean absolute difference between consecutive frames < [STABLE_DIFF] → the
 *    phone is being held still over a page;
 *  * after [STABLE_FRAMES] stable frames (and if the scene is bright enough) we
 *    fire the shutter once;
 *  * then we disarm until the scene changes again ([MOTION_TO_REARM]) plus a
 *    cooldown, so one page never produces five shots.
 *
 * Deliberately heuristic and dependency-free — no ML model needed.
 */
class AutoShutterAnalyzer(
    private val onStable: () -> Unit
) : ImageAnalysis.Analyzer {

    private var previous: ByteArray? = null
    private var stableFrames = 0
    private var cooldownUntil = 0L
    private var armed = true

    override fun analyze(image: ImageProxy) {
        try {
            val plane = image.planes.firstOrNull() ?: return
            val buffer = plane.buffer
            val size = buffer.remaining()
            if (size <= 0) return

            val data = ByteArray(size)
            buffer.get(data)

            val previousFrame = previous
            previous = data
            if (previousFrame == null || previousFrame.size != data.size) return

            val now = System.currentTimeMillis()
            if (now < cooldownUntil) {
                armed = false
                return
            }

            var diffSum = 0L
            var lumaSum = 0L
            var samples = 0
            var index = 0
            val step = if (data.size > 200_000) 11 else 7

            while (index < data.size) {
                val current = data[index].toInt() and 0xFF
                val before = previousFrame[index].toInt() and 0xFF
                diffSum += abs(current - before)
                lumaSum += current
                samples++
                index += step
            }
            if (samples == 0) return

            val meanDiff = diffSum.toDouble() / samples
            val meanLuma = lumaSum.toDouble() / samples

            if (!armed) {
                if (meanDiff > MOTION_TO_REARM) armed = true
                return
            }

            if (meanLuma < MIN_LUMA) { // too dark to be a page
                stableFrames = 0
                return
            }

            if (meanDiff < STABLE_DIFF) {
                stableFrames++
                if (stableFrames >= STABLE_FRAMES) {
                    stableFrames = 0
                    armed = false
                    cooldownUntil = now + COOLDOWN_MS
                    onStable()
                }
            } else {
                stableFrames = 0
            }
        } catch (t: Throwable) {
            // An analyser must never take down the camera pipeline.
        } finally {
            image.close()
        }
    }

    private companion object {
        const val STABLE_DIFF = 2.2
        const val MOTION_TO_REARM = 7.0
        const val STABLE_FRAMES = 8
        const val COOLDOWN_MS = 2_500L
        const val MIN_LUMA = 45.0
    }
}
