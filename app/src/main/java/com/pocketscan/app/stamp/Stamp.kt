package com.pocketscan.app.stamp

import android.graphics.Bitmap

/** Whether a saved mark is a rubber stamp or a handwritten signature (they clean up differently). */
enum class StampKind(val label: String) {
    STAMP("Stamp"),
    SIGNATURE("Signature");

    companion object {
        fun fromName(name: String?): StampKind =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: STAMP
    }
}

/**
 * A stamp or signature the user has kept: a PNG **with a transparent background**, stored in
 * app-private storage, reusable on any page of any scan.
 */
data class Stamp(
    val id: String,
    val name: String,
    val kind: StampKind,
    /** Absolute path of the transparent PNG. */
    val path: String,
    val createdAt: Long,
    /** Size of the PNG, so the UI can lay it out without decoding it twice. */
    val width: Int = 0,
    val height: Int = 0
) {
    val aspectRatio: Float
        get() = if (width > 0 && height > 0) width.toFloat() / height else 1f
}

/**
 * Where a stamp sits on a page, in resolution-independent terms.
 *
 * Everything is a fraction of the **page**, never a pixel count, so the same placement works
 * whether the preview is 400 px wide or the stored page is 4000 px wide.
 */
data class StampPlacement(
    /** Centre of the stamp, 0..1 across the page width. */
    val centerX: Float = 0.5f,
    /** Centre of the stamp, 0..1 down the page height. */
    val centerY: Float = 0.85f,
    /** Stamp width as a fraction of the page width. */
    val widthFraction: Float = 0.32f,
    val rotationDegrees: Float = 0f
)

/** Result of flattening a stamp onto a page. */
data class StampedPage(val bitmap: Bitmap, val placement: StampPlacement)
