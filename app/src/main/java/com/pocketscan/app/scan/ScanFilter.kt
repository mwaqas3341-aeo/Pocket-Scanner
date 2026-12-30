package com.pocketscan.app.scan

/**
 * The image treatments offered in the crop/filter editor.
 *
 * Mirrors CamScanner's presets (Original / Lighten / Magic Color / Grayscale / B&W /
 * B&W 2) plus an explicit Auto. [id] values are persisted in the database, so never
 * rename them — add new presets at the end instead.
 */
enum class ScanFilter(val id: String, val label: String, val hint: String) {
    ORIGINAL("original", "Original", "No enhancement"),
    AUTO("auto", "Auto", "Stretch levels, keep colour"),
    LIGHTEN("lighten", "Lighten", "Brighter, for colourful pages"),
    MAGIC_COLOR("magic", "Magic Color", "Readable colour, small file"),
    GRAYSCALE("gray", "Gray", "Smallest file"),
    B_AND_W("bw", "B&W", "Printed text, soft edges"),
    B_AND_W_2("bw2", "B&W 2", "Hard black & white, smallest");

    companion object {
        fun fromId(id: String?): ScanFilter =
            entries.firstOrNull { it.id == id } ?: ORIGINAL
    }
}
