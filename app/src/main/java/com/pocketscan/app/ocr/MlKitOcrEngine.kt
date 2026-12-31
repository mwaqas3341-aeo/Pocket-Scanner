package com.pocketscan.app.ocr

import android.content.Context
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
 * On-device OCR via ML Kit's Latin text recogniser.
 *
 * The recogniser comes from **Google Play services** rather than from the APK: the model is
 * fetched once, silently, on an unmetered connection ([OcrModel]). Everything the recogniser
 * does still happens on the phone — no API key, no per-scan cost, and no image ever leaves the
 * device.
 *
 * Want another script? Add the matching artifact and swap the options:
 *   com.google.android.gms:play-services-mlkit-text-recognition-chinese
 *       -> ChineseTextRecognizerOptions.Builder().build()
 *   ...-devanagari / -japanese / -korean
 *
 * @param context used to report whether the model has finished arriving; when null the engine
 *   simply reports whatever ML Kit says.
 * @param trackModel false while the model download is itself being probed, so a failure is not
 *   mistaken for "the model is missing" and does not recurse.
 */
class MlKitOcrEngine(
    private val context: Context? = null,
    private val trackModel: Boolean = true
) : OcrEngine {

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
                    if (!continuation.isActive) return@addOnFailureListener
                    // A recogniser that has not been downloaded yet is not a broken scan. Say
                    // what is actually happening instead of "recognition failed".
                    val missing = trackModel &&
                        context != null &&
                        !OcrModel.isReady(context)
                    continuation.resumeWithException(
                        if (missing) OcrModelMissingException() else error
                    )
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

/**
 * Thrown while the recogniser is still being fetched by Google Play services.
 *
 * The message is meant for the user: it explains the wait and makes clear that nothing is lost —
 * the scan, its pages and every export still work, only the searchable text waits.
 */
class OcrModelMissingException : IllegalStateException(OcrModel.WAITING_MESSAGE)
