package com.pocketscan.app.scan

/** The image treatments offered in the crop/filter editor. */
enum class ScanFilter(val id: String, val label: String) {
    ORIGINAL("original", "Original"),
    AUTO("auto", "Auto"),
    MAGIC_COLOR("magic", "Magic"),
    GRAYSCALE("gray", "Gray"),
    B_AND_W("bw", "B&W");

    companion object {
        fun fromId(id: String?): ScanFilter =
            ScanFilter.entries.firstOrNull { it.id == id } ?: ORIGINAL
    }
}
