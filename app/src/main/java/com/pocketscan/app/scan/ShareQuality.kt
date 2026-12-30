package com.pocketscan.app.scan

/**
 * How hard an export is squeezed, asked for every time the user shares or saves pages.
 *
 * The three steps trade pixels and JPEG quality for size; they are the only knobs, so the
 * result is predictable: a page is re-encoded at [maxDimension] on its long edge and
 * [jpegQuality] when it is a JPG, and drawn into the PDF at [maxDimension] when it is a PDF
 * (a smaller bitmap inside the same A4 page is a smaller file).
 *
 * Order matters: [GOOD] is the smallest, [EXCELLENT] the largest.
 */
enum class ShareQuality(
    val label: String,
    val blurb: String,
    /** Longest edge kept, in pixels. 0 = keep the original resolution. */
    val maxDimension: Int,
    /** JPEG quality used when a file really has to be re-encoded. */
    val jpegQuality: Int
) {
    GOOD(
        label = "Good",
        blurb = "Smallest file — fine for WhatsApp, chat and quick e-mail",
        maxDimension = 1200,
        jpegQuality = 60
    ),
    BEST(
        label = "Best",
        blurb = "Recommended — text stays crisp, size stays sensible",
        maxDimension = 1800,
        jpegQuality = 80
    ),
    EXCELLENT(
        label = "Excellent",
        blurb = "Maximum detail — biggest file, best for printing and archiving",
        maxDimension = 2800,
        jpegQuality = 94
    );

    /** e.g. "Best · 1800 px · JPEG 80" — shown under the label in the picker. */
    val detail: String
        get() = "$maxDimension px · JPEG $jpegQuality"
}
