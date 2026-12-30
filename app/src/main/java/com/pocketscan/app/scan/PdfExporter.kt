package com.pocketscan.app.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.pocketscan.app.ocr.OcrWord
import java.io.File

/** One page of the exported PDF: the image plus its (optional) OCR word boxes. */
data class PdfPage(
    val bitmap: Bitmap,
    val words: List<OcrWord> = emptyList(),
    /** Dimensions of the bitmap the [words] boxes were measured on. */
    val sourceWidth: Int = bitmap.width,
    val sourceHeight: Int = bitmap.height
)

/**
 * Writes a multi-page A4 PDF. When [PdfPage.words] is present the page also gets
 * an **invisible text layer**: near-transparent text drawn on top of the image at
 * the OCR box positions.
 *
 * Result: the PDF looks like a normal scan but every word is selectable, copyable
 * and findable by Ctrl/⌘+F, Acrobat, Google Drive, Preview, etc.
 *
 * A4 at 72 dpi = 595 x 842 points.
 */
class PdfExporter(private val context: Context) {

    private val pageWidth = 595
    private val pageHeight = 842
    private val margin = 24f

    fun export(pages: List<PdfPage>, fileName: String, directory: File? = null): File {
        val targetDir = directory ?: File(context.cacheDir, "exports").apply { mkdirs() }
        if (!targetDir.exists()) targetDir.mkdirs()
        val safeName = if (fileName.endsWith(".pdf", ignoreCase = true)) fileName else "$fileName.pdf"
        val output = File(targetDir, safeName)

        val document = PdfDocument()
        val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val textPaint = Paint().apply {
            isAntiAlias = true
            typeface = Typeface.SANS_SERIF
            // Alpha 1/255: invisible on screen, but the glyphs are still written
            // into the PDF content stream, which is what search/extraction reads.
            color = Color.argb(1, 0, 0, 0)
        }

        try {
            pages.forEachIndexed { index, page ->
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
                val pdfPage = document.startPage(pageInfo)
                val canvas: Canvas = pdfPage.canvas
                canvas.drawColor(Color.WHITE)

                val availableWidth = pageWidth - margin * 2
                val availableHeight = pageHeight - margin * 2
                val bitmap = page.bitmap
                val scale = minOf(
                    availableWidth / bitmap.width.toFloat(),
                    availableHeight / bitmap.height.toFloat()
                )
                val drawWidth = bitmap.width * scale
                val drawHeight = bitmap.height * scale
                val left = (pageWidth - drawWidth) / 2f
                val top = (pageHeight - drawHeight) / 2f

                canvas.drawBitmap(
                    bitmap,
                    null,
                    RectF(left, top, left + drawWidth, top + drawHeight),
                    imagePaint
                )

                if (page.words.isNotEmpty()) {
                    drawTextLayer(
                        canvas = canvas,
                        paint = textPaint,
                        words = page.words,
                        originLeft = left,
                        originTop = top,
                        drawnWidth = drawWidth,
                        drawnHeight = drawHeight,
                        sourceWidth = page.sourceWidth.coerceAtLeast(1),
                        sourceHeight = page.sourceHeight.coerceAtLeast(1)
                    )
                }

                document.finishPage(pdfPage)
            }

            output.outputStream().use { document.writeTo(it) }
        } finally {
            document.close()
        }

        return output
    }

    private fun drawTextLayer(
        canvas: Canvas,
        paint: Paint,
        words: List<OcrWord>,
        originLeft: Float,
        originTop: Float,
        drawnWidth: Float,
        drawnHeight: Float,
        sourceWidth: Int,
        sourceHeight: Int
    ) {
        val scaleX = drawnWidth / sourceWidth
        val scaleY = drawnHeight / sourceHeight

        for (word in words) {
            if (word.text.isBlank()) continue

            val x0 = originLeft + word.left * scaleX
            val x1 = originLeft + word.right * scaleX
            val y1 = originTop + word.bottom * scaleY
            val y0 = originTop + word.top * scaleY

            val boxHeight = (y1 - y0).coerceAtLeast(3f)
            paint.textSize = boxHeight
            paint.textScaleX = 1f

            val naturalWidth = paint.measureText(word.text)
            if (naturalWidth > 0.5f) {
                // Nudge the glyph width towards the visual box so selection
                // highlights line up with the image, but keep it readable.
                paint.textScaleX = ((x1 - x0) / naturalWidth).coerceIn(0.55f, 1.8f)
            }

            canvas.drawText(word.text, x0, y1, paint)
        }

        paint.textScaleX = 1f
    }
}
