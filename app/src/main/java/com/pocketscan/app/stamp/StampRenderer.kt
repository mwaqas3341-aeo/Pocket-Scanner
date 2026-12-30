package com.pocketscan.app.stamp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import kotlin.math.max

/**
 * Draws a transparent stamp onto a page and returns the flattened result.
 *
 * The placement is expressed as fractions of the page, so the stamp lands in the same spot
 * whether it is being previewed on a 900 px canvas or flattened into a 3000 px scan — the
 * preview and the saved page cannot drift apart.
 */
object StampRenderer {

    fun flatten(page: Bitmap, stamp: Bitmap, placement: StampPlacement): Bitmap {
        val mutable = page.copy(Bitmap.Config.ARGB_8888, true)
            ?: Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(mutable)

        val targetWidth = (page.width * placement.widthFraction).coerceAtLeast(8f)
        val scale = targetWidth / max(1, stamp.width)
        val centerX = page.width * placement.centerX
        val centerY = page.height * placement.centerY

        val matrix = Matrix().apply {
            postTranslate(-stamp.width / 2f, -stamp.height / 2f)
            postScale(scale, scale)
            postRotate(placement.rotationDegrees)
            postTranslate(centerX, centerY)
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = 255
        }
        canvas.drawBitmap(stamp, matrix, paint)
        return mutable
    }

    /** Sanity-clamps a placement so a runaway pinch can't push the mark off the page. */
    fun clamp(placement: StampPlacement): StampPlacement = placement.copy(
        centerX = placement.centerX.coerceIn(0.02f, 0.98f),
        centerY = placement.centerY.coerceIn(0.02f, 0.98f),
        widthFraction = placement.widthFraction.coerceIn(0.05f, 0.95f),
        rotationDegrees = ((placement.rotationDegrees % 360f) + 360f) % 360f
    )
}
