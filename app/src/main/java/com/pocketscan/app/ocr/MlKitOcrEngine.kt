package com.pocketscan.app.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * On-device OCR via ML Kit's bundled Latin text recogniser.
 * Works fully offline, no API key, no per-scan cost.
 *
 * Want another script? Add the matching artifact and swap the options:
 *   com.google.android.gms:play-services-mlkit-text-recognition-chinese
 *       -> ChineseTextRecognizerOptions.Builder().build()
 *   ...-devanagari / -japanese / -korean
 */
class MlKitOcrEngine : OcrEngine {

    override val displayName: String = "ML Kit · on-device"

    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    override suspend fun recognize(bitmap: Bitmap): OcrResult =
        suspendCancellableCoroutine { continuation ->
            val image = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    if (continuation.isActive) {
                        continuation.resume(visionText.toOcrResult(bitmap.width, bitmap.height))
                    }
                }
                .addOnFailureListener { error ->
                    if (continuation.isActive) continuation.resumeWithException(error)
                }
        }

    /**
     * Words (not lines) are what we keep: they give the finest boxes for the PDF
     * text layer, and the full text is reconstructed in reading order.
     */
    private fun Text.toOcrResult(bitmapWidth: Int, bitmapHeight: Int): OcrResult {
        val words = ArrayList<OcrWord>()
        val textBuilder = StringBuilder()

        for (block in textBlocks) {
            if (textBuilder.isNotEmpty()) textBuilder.append('\n')
            block.lines.forEachIndexed { lineIndex, line ->
                if (lineIndex > 0) textBuilder.append('\n')
                textBuilder.append(line.text)

                for (element in line.elements) {
                    val box = element.boundingBox ?: continue
                    val left = box.left.coerceIn(0, bitmapWidth).toFloat()
                    val top = box.top.coerceIn(0, bitmapHeight).toFloat()
                    val right = box.right.coerceIn(0, bitmapWidth).toFloat()
                    val bottom = box.bottom.coerceIn(0, bitmapHeight).toFloat()
                    if (right <= left || bottom <= top) continue
                    words += OcrWord(element.text, left, top, right, bottom)
                }
            }
        }

        return OcrResult(text = textBuilder.toString().trim(), words = words)
    }

    override fun close() {
        runCatching { recognizer.close() }
    }
}
