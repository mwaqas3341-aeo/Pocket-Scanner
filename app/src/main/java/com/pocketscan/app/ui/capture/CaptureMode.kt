package com.pocketscan.app.ui.capture

/**
 * How a new scan is captured.
 *
 * The question is asked *before* the camera opens, because it changes the camera: single page
 * shoots exactly one frame and hands it straight to the crop editor, batch keeps shooting and
 * collects pages into one document.
 */
enum class CaptureMode(val id: String) {
    SINGLE("single"),
    BATCH("batch");

    companion object {
        fun fromId(id: String?): CaptureMode =
            entries.firstOrNull { it.id == id } ?: BATCH
    }
}
