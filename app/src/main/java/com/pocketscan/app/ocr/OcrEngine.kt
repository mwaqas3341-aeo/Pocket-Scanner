package com.pocketscan.app.ocr

import android.graphics.Bitmap

/**
 * One recognised word plus its bounding box in *pixels of the bitmap that was
 * passed to [OcrEngine.recognize]*.
 *
 * Word boxes are what make a page "searchable" rather than just "has some text":
 * they let us paint an invisible, selectable text layer into the PDF at exactly
 * the right spot on the image.
 */
data class OcrWord(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class OcrResult(
    val text: String,
    val words: List<OcrWord> = emptyList()
) {
    val isEmpty: Boolean get() = text.isBlank()

    companion object {
        val EMPTY = OcrResult("")
    }
}

/**
 * Abstraction over the OCR provider. Swap [MlKitOcrEngine] for a Tesseract or
 * cloud implementation without touching the UI or the repository.
 */
interface OcrEngine {
    suspend fun recognize(bitmap: Bitmap): OcrResult

    /** Human readable engine name shown in the OCR screen. */
    val displayName: String

    fun close() = Unit
}
