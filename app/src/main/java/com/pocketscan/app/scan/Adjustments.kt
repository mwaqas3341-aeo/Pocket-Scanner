package com.pocketscan.app.scan

/**
 * The manual "equaliser" that CamScanner puts under brightness / contrast / detail.
 *
 * Values are stored per page and applied *after* the crop and the filter, so they
 * are always reversible: the untouched capture is still on disk.
 *
 *  * [brightness] -100..100 — shifts every channel, 0 leaves the image alone.
 *  * [contrast]   -100..100 — 0 = unchanged, +100 ≈ 2× contrast about mid grey.
 *  * [detail]        0..100 — unsharp-mask amount, 0 = off.
 */
data class Adjustments(
    val brightness: Int = 0,
    val contrast: Int = 0,
    val detail: Int = 0
) {
    val isIdentity: Boolean
        get() = brightness == 0 && contrast == 0 && detail == 0

    fun clamped(): Adjustments = Adjustments(
        brightness = brightness.coerceIn(-100, 100),
        contrast = contrast.coerceIn(-100, 100),
        detail = detail.coerceIn(0, 100)
    )

    companion object {
        val NONE = Adjustments()
    }
}
