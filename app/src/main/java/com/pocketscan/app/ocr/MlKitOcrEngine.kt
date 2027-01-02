package com.pocketscan.app.ocr

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.TextRecognizerOptionsInterface
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.pocketscan.app.data.OcrLanguagePreferences
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * On-device OCR via ML Kit, for whichever script is chosen in Profile ([OcrScript]).
 *
 * Every recogniser comes from **Google Play services** rather than from the APK: each script's
 * model is fetched once, silently, on an unmetered connection ([OcrModel]). Everything the
 * recognisers do still happens on the phone — no API key, no per-scan cost, and no image ever
 * leaves the device. Adding four scripts therefore costs a few hundred kilobytes of client code
 * and nothing at all in downloads until somebody actually picks one.
 *
 * One client per script is created on demand and kept, so switching back and forth between two
 * scripts does not pay for a new client each time, and a script that was never chosen never even
 * asks Play services for its model.
 *
 * @param context used to read the chosen script and to report whether that script's model has
 *   finished arriving; when null the engine reads Latin and reports whatever ML Kit says.
 * @param trackModel false while the model download is itself being probed, so a failure is not
 *   mistaken for "the model is missing" and does not recurse.
 * @param scriptOverride forces a script — the warm-up probe uses it to fetch the model for the
 *   script that is about to be used, even while the setting is being changed.
 */
class MlKitOcrEngine(
    private val context: Context? = null,
    private val trackModel: Boolean = true,
    private val scriptOverride: OcrScript? = null
) : OcrEngine {

    override val displayName: String
        get() = "ML Kit · ${script().label} · on-device"

    /** One recogniser per script, created the first time that script is actually used. */
    private val recognizers = HashMap<OcrScript, TextRecognizer>()

    private fun script(): OcrScript =
        scriptOverride ?: context?.let { OcrLanguagePreferences.current(it) } ?: OcrScript.DEFAULT

    private fun options(script: OcrScript): TextRecognizerOptionsInterface = when (script) {
        OcrScript.LATIN -> TextRecognizerOptions.DEFAULT_OPTIONS
        OcrScript.DEVANAGARI -> DevanagariTextRecognizerOptions.Builder().build()
        OcrScript.CHINESE -> ChineseTextRecognizerOptions.Builder().build()
        OcrScript.JAPANESE -> JapaneseTextRecognizerOptions.Builder().build()
        OcrScript.KOREAN -> KoreanTextRecognizerOptions.Builder().build()
    }

    @Synchronized
    private fun recognizer(script: OcrScript): TextRecognizer =
        recognizers.getOrPut(script) { TextRecognition.getClient(options(script)) }

    override suspend fun recognize(bitmap: Bitmap): OcrResult {
        val script = script()
        val recognizer = try {
            recognizer(script)
        } catch (error: Throwable) {
            // A client that cannot even be created means the module is not on the phone yet.
            throw OcrModelMissingException(script)
        }

        return suspendCancellableCoroutine { continuation ->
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
                        !OcrModel.isReady(context, script)
                    continuation.resumeWithException(
                        if (missing) OcrModelMissingException(script) else error
                    )
                }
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
        synchronized(recognizers) {
            recognizers.values.forEach { recognizer -> runCatching { recognizer.close() } }
            recognizers.clear()
        }
    }
}

/**
 * Thrown while the recogniser for a script is still being fetched by Google Play services.
 *
 * The message is meant for the user: it explains the wait and makes clear that nothing is lost —
 * the scan, its pages and every export still work, only the searchable text waits.
 */
class OcrModelMissingException(
    val script: OcrScript = OcrScript.DEFAULT
) : IllegalStateException(OcrModel.waitingMessage(script))
