package com.pocketscan.app.scan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The marks that can be drawn as a single [AnnotationOp.Shape]. */
enum class ShapeKind(val label: String) {
    HIGHLIGHT("Highlight"),
    ARROW("Arrow"),
    RECT("Box"),
    ELLIPSE("Circle")
}

/**
 * One edit made on a page. Ops are kept as a list instead of baking them into the bitmap, so
 * undo/redo is just "drop the last op and render again" — no bitmap snapshots, no memory
 * spikes on a 3000 px scan.
 */
sealed class AnnotationOp {

    /** Text placed on the page. [nx]/[ny] are the **centre** of the text, 0..1 of the image. */
    data class Text(
        val id: String,
        val text: String,
        val nx: Float,
        val ny: Float,
        /** Cap height as a fraction of the image width — keeps the look across page sizes. */
        val sizeFraction: Float,
        val color: Int,
        val family: String,
        val bold: Boolean = false,
        val italic: Boolean = false
    ) : AnnotationOp()

    /**
     * A brush stroke. [points] are normalised, [radiusFraction] is relative to the image width.
     * Every dab is filled with the average colour of the paper *around* the brush, which is
     * what makes an erased spot look like blank paper rather than a white blob.
     */
    data class Erase(
        val points: List<Pair<Float, Float>>,
        val radiusFraction: Float,
        /** Fat, careful mode used by "Remove watermark". */
        val thorough: Boolean = false
    ) : AnnotationOp()

    /**
     * A drawn mark: a highlighter swipe, an arrow, a box or a circle.
     *
     * Start and end are the drag's corners in 0..1 page coordinates; every shape is defined by
     * them, which keeps one op for four tools.
     */
    data class Shape(
        val kind: ShapeKind,
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
        val color: Int,
        /** Stroke as a fraction of the page width. */
        val thicknessFraction: Float = 0.008f
    ) : AnnotationOp()

    /**
     * A footer line: "Page 3 of 12", a date, a case number.
     *
     * [alignment] is 0 = left, 1 = centre, 2 = right; [baselineFraction] is where the text sits
     * down the page, so the same op works on any page size.
     */
    data class Footer(
        val text: String,
        val color: Int,
        val sizeFraction: Float,
        val alignment: Int = 1,
        val baselineFraction: Float = 0.955f,
        val family: String = "sans-serif",
        val bold: Boolean = false
    ) : AnnotationOp()

    data class Watermark(
        val text: String,
        val color: Int,
        /** 0..255. */
        val alpha: Int,
        val sizeFraction: Float,
        /** Tiled across the page (classic) or one mark in the middle. */
        val tiled: Boolean,
        val degrees: Float = -30f
    ) : AnnotationOp()
}

/**
 * Draws [AnnotationOp]s onto a page image.
 *
 * Ordered: ops are replayed in the order they were added, so an eraser stroke drawn before a
 * piece of text never covers it.
 */
object PageAnnotator {

    fun render(base: Bitmap, ops: List<AnnotationOp>): Bitmap {
        val out = base.copy(Bitmap.Config.ARGB_8888, true) ?: base
        val canvas = Canvas(out)
        for (op in ops) {
            when (op) {
                is AnnotationOp.Erase -> erase(out, canvas, op)
                is AnnotationOp.Watermark -> drawWatermark(canvas, out.width, out.height, op)
                is AnnotationOp.Text -> drawText(canvas, out.width, out.height, op)
                is AnnotationOp.Footer -> drawFooter(canvas, out.width, out.height, op)
                is AnnotationOp.Shape -> drawShape(canvas, out.width, out.height, op)
            }
        }
        return out
    }

    // ------------------------------------------------------------------ erase

    private fun erase(bitmap: Bitmap, canvas: Canvas, op: AnnotationOp.Erase) {
        if (op.points.isEmpty()) return

        val width = bitmap.width
        val height = bitmap.height
        val radius = (op.radiusFraction * width).coerceAtLeast(2f)
        val ring = radius * if (op.thorough) 1.35f else 1.8f
        val samples = 10

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            strokeCap = Paint.Cap.ROUND
        }

        var previousX = -1f
        var previousY = -1f

        for (point in op.points) {
            val px = point.first * width
            val py = point.second * height

            var red = 0
            var green = 0
            var blue = 0
            var count = 0
            for (i in 0 until samples) {
                val angle = (2.0 * Math.PI * i / samples).toFloat()
                val sx = (px + cos(angle) * ring).toInt().coerceIn(0, width - 1)
                val sy = (py + sin(angle) * ring).toInt().coerceIn(0, height - 1)
                val pixel = bitmap.getPixel(sx, sy)
                // Ignore very dark pixels: they are usually the ink being erased, and
                // averaging them back in would smear grey over the hole.
                val luminance = 0.299 * Color.red(pixel) + 0.587 * Color.green(pixel) +
                    0.114 * Color.blue(pixel)
                if (luminance < 40) continue
                red += Color.red(pixel)
                green += Color.green(pixel)
                blue += Color.blue(pixel)
                count++
            }

            val colour = if (count == 0) Color.WHITE else Color.rgb(red / count, green / count, blue / count)
            paint.color = colour

            if (previousX >= 0f) {
                paint.strokeWidth = radius * 2f
                paint.style = Paint.Style.STROKE
                canvas.drawLine(previousX, previousY, px, py, paint)
                paint.style = Paint.Style.FILL
            }
            canvas.drawCircle(px, py, radius, paint)

            previousX = px
            previousY = py
        }
    }

    // -------------------------------------------------------------- watermark

    /** Highlight, arrow, rectangle or ellipse — all from one start/end pair. */
    private fun drawShape(canvas: Canvas, width: Int, height: Int, op: AnnotationOp.Shape) {
        val left = min(op.startX, op.endX) * width
        val right = max(op.startX, op.endX) * width
        val top = min(op.startY, op.endY) * height
        val bottom = max(op.startY, op.endY) * height

        val thickness = max(2f, op.thicknessFraction * width)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = op.color
            style = Paint.Style.STROKE
            strokeWidth = thickness
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        when (op.kind) {
            // A highlighter is a fat, translucent bar rather than a line.
            ShapeKind.HIGHLIGHT -> {
                paint.alpha = 110
                paint.style = Paint.Style.FILL
                paint.strokeWidth = 0f
                val band = max(thickness * 3f, (bottom - top))
                val mid = (top + bottom) / 2f
                canvas.drawRoundRect(
                    RectF(left, mid - band / 2f, right, mid + band / 2f),
                    band / 2f,
                    band / 2f,
                    paint
                )
            }

            ShapeKind.RECT -> canvas.drawRect(
                RectF(left, top, max(right, left + thickness), max(bottom, top + thickness)),
                paint
            )

            ShapeKind.ELLIPSE -> canvas.drawOval(
                RectF(left, top, max(right, left + thickness), max(bottom, top + thickness)),
                paint
            )

            ShapeKind.ARROW -> {
                val sx = op.startX * width
                val sy = op.startY * height
                val ex = op.endX * width
                val ey = op.endY * height
                canvas.drawLine(sx, sy, ex, ey, paint)

                // Head: two short strokes back from the tip, along the line's angle.
                val angle = atan2((ey - sy).toDouble(), (ex - sx).toDouble())
                val head = (thickness * 4.5f).toFloat()
                val spread = Math.toRadians(26.0)
                val leftAngle = angle + Math.PI - spread
                val rightAngle = angle + Math.PI + spread
                canvas.drawLine(
                    ex, ey,
                    ex + (head * cos(leftAngle)).toFloat(),
                    ey + (head * sin(leftAngle)).toFloat(),
                    paint
                )
                canvas.drawLine(
                    ex, ey,
                    ex + (head * cos(rightAngle)).toFloat(),
                    ey + (head * sin(rightAngle)).toFloat(),
                    paint
                )
            }
        }
    }

    /**
     * Footers are drawn on a faint strip of the page's own paper colour, so the line stays
     * readable on a dark scan without looking like a white label was stuck on.
     */
    private fun drawFooter(canvas: Canvas, width: Int, height: Int, op: AnnotationOp.Footer) {
        if (op.text.isBlank()) return
        val paint = textPaint(op.color, 255, 1f, op.family, op.bold, false)
        paint.textSize = max(8f, op.sizeFraction * width)
        paint.textAlign = when (op.alignment) {
            0 -> Paint.Align.LEFT
            2 -> Paint.Align.RIGHT
            else -> Paint.Align.CENTER
        }

        val margin = width * 0.045f
        val x = when (op.alignment) {
            0 -> margin
            2 -> width - margin
            else -> width / 2f
        }
        val baseline = (height * op.baselineFraction)
            .coerceIn(paint.textSize, height - paint.textSize * 0.2f)

        canvas.drawText(op.text, x, baseline, paint)
    }

    private fun drawWatermark(canvas: Canvas, width: Int, height: Int, op: AnnotationOp.Watermark) {
        if (op.text.isBlank()) return
        val paint = textPaint(op.color, op.alpha, 1f, "sans-serif", true, false)
        paint.textSize = max(10f, op.sizeFraction * width)
        paint.textAlign = Paint.Align.CENTER

        val textWidth = paint.measureText(op.text)
        if (!op.tiled) {
            canvas.save()
            canvas.rotate(op.degrees, width / 2f, height / 2f)
            canvas.drawText(op.text, width / 2f, height / 2f, paint)
            canvas.restore()
            return
        }

        val stepX = textWidth + paint.textSize * 1.6f
        val stepY = paint.textSize * 3.2f
        canvas.save()
        canvas.rotate(op.degrees, width / 2f, height / 2f)
        // Rotating shrinks the visible area; overscan so the tiles still cover the corners.
        val overscan = ((width + height).toFloat())
        var y = -overscan
        while (y < height + overscan) {
            var x = -overscan
            val offset = if (((y / stepY).toInt()) % 2 == 0) 0f else stepX / 2f
            while (x < width + overscan) {
                canvas.drawText(op.text, x + offset, y, paint)
                x += stepX
            }
            y += stepY
        }
        canvas.restore()
    }

    // ------------------------------------------------------------------- text

    private fun drawText(canvas: Canvas, width: Int, height: Int, op: AnnotationOp.Text) {
        if (op.text.isBlank()) return
        val paint = textPaint(op.color, 255, 1f, op.family, op.bold, op.italic)
        paint.textSize = max(8f, op.sizeFraction * width)
        paint.textAlign = Paint.Align.CENTER

        val lines = op.text.split("\n")
        val lineHeight = paint.textSize * 1.18f
        var baseline = op.ny * height - (lineHeight * (lines.size - 1)) / 2f
        for (line in lines) {
            canvas.drawText(line, op.nx * width, baseline, paint)
            baseline += lineHeight
        }
    }

    private fun textPaint(
        color: Int,
        alpha: Int,
        scale: Float,
        family: String,
        bold: Boolean,
        italic: Boolean
    ): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        this.alpha = alpha.coerceIn(0, 255)
        style = Paint.Style.FILL
        typeface = typefaceFor(family, bold, italic)
        isSubpixelText = true
        letterSpacing = 0f * scale
    }

    /**
     * Any font family the phone reports. A family the system does not know silently falls back
     * to the default sans face, so a page shared from another phone still renders.
     */
    fun typefaceFor(family: String, bold: Boolean, italic: Boolean): Typeface {
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        return runCatching { Typeface.create(family, style) }
            .getOrDefault(Typeface.create(Typeface.SANS_SERIF, style))
    }

    /** The ink colours offered in the editor — a palette instead of a colour wheel. */
    val palette: List<Int> = listOf(
        Color.BLACK,
        Color.rgb(0x1F, 0x3A, 0x93),
        Color.rgb(0xC6, 0x28, 0x28),
        Color.rgb(0x2E, 0x7D, 0x32),
        Color.rgb(0x6A, 0x1B, 0x9A),
        Color.rgb(0xEF, 0x6C, 0x00),
        Color.rgb(0x00, 0x83, 0x8F),
        Color.WHITE
    )
}
