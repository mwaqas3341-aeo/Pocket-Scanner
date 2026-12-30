package com.pocketscan.app.ui.crop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import com.pocketscan.app.scan.NormQuad

/** Screen-space conversion helpers. */
fun NormQuad.toOffsets(size: Size): List<Offset> = listOf(
    Offset(tlX * size.width, tlY * size.height),
    Offset(trX * size.width, trY * size.height),
    Offset(brX * size.width, brY * size.height),
    Offset(blX * size.width, blY * size.height)
)

fun offsetsToQuad(points: List<Offset>, size: Size): NormQuad = NormQuad(
    tlX = (points[0].x / size.width).coerceIn(0f, 1f),
    tlY = (points[0].y / size.height).coerceIn(0f, 1f),
    trX = (points[1].x / size.width).coerceIn(0f, 1f),
    trY = (points[1].y / size.height).coerceIn(0f, 1f),
    brX = (points[2].x / size.width).coerceIn(0f, 1f),
    brY = (points[2].y / size.height).coerceIn(0f, 1f),
    blX = (points[3].x / size.width).coerceIn(0f, 1f),
    blY = (points[3].y / size.height).coerceIn(0f, 1f)
)

/**
 * Four draggable corner handles over the page.
 * Drag a corner to reshape the crop quad; the area outside is dimmed so the
 * page jumps out at you.
 */
@Composable
fun CropOverlay(
    quad: NormQuad,
    onQuadChange: (NormQuad) -> Unit,
    modifier: Modifier = Modifier
) {
    var canvasSize by remember { mutableStateOf(Size.Zero) }
    var dragIndex by remember { mutableStateOf(-1) }

    val currentQuad by rememberUpdatedState(quad)
    val currentOnChange by rememberUpdatedState(onQuadChange)

    Canvas(
        modifier = modifier
            .onSizeChanged { canvasSize = Size(it.width.toFloat(), it.height.toFloat()) }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { position ->
                        if (canvasSize.width <= 0f) return@detectDragGestures
                        val points = currentQuad.toOffsets(canvasSize)
                        var bestIndex = -1
                        var bestDistance = Float.MAX_VALUE
                        points.forEachIndexed { index, point ->
                            val distance = (point - position).getDistance()
                            if (distance < bestDistance) {
                                bestDistance = distance
                                bestIndex = index
                            }
                        }
                        val threshold = canvasSize.width * 0.18f
                        dragIndex = if (bestDistance <= threshold) bestIndex else -1
                    },
                    onDragEnd = { dragIndex = -1 },
                    onDragCancel = { dragIndex = -1 }
                ) { change, dragAmount ->
                    change.consume()
                    val index = dragIndex
                    if (index < 0 || canvasSize.width <= 0f) return@detectDragGestures
                    val points = currentQuad.toOffsets(canvasSize).toMutableList()
                    val moved = points[index] + dragAmount
                    points[index] = Offset(
                        moved.x.coerceIn(0f, canvasSize.width),
                        moved.y.coerceIn(0f, canvasSize.height)
                    )
                    currentOnChange(offsetsToQuad(points, canvasSize))
                }
            }
    ) {
        val size = Size(this.size.width, this.size.height)
        if (size.width <= 0f || size.height <= 0f) return@Canvas

        val points = quad.toOffsets(size)
        val quadPath = Path().apply {
            moveTo(points[0].x, points[0].y)
            lineTo(points[1].x, points[1].y)
            lineTo(points[2].x, points[2].y)
            lineTo(points[3].x, points[3].y)
            close()
        }

        // Dim everything outside the quad.
        val mask = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(Offset.Zero, size))
            addPath(quadPath)
        }
        drawPath(mask, Color.Black.copy(alpha = 0.55f))

        // Quad outline + rule-of-thirds grid.
        drawPath(quadPath, Color.White, style = Stroke(width = 3f))
        for (i in 1..2) {
            val t = i / 3f
            val top = lerp(points[0], points[1], t)
            val bottom = lerp(points[3], points[2], t)
            val left = lerp(points[0], points[3], t)
            val right = lerp(points[1], points[2], t)
            drawLine(Color.White.copy(alpha = 0.35f), top, bottom, strokeWidth = 1.5f)
            drawLine(Color.White.copy(alpha = 0.35f), left, right, strokeWidth = 1.5f)
        }

        // Corner handles.
        points.forEach { point ->
            drawCircle(Color.White.copy(alpha = 0.25f), radius = 20f, center = point)
            drawCircle(Color.White, radius = 11f, center = point)
            drawCircle(Color(0xFF2563EB), radius = 11f, center = point, style = Stroke(width = 3.5f))
        }
    }
}

private fun lerp(start: Offset, end: Offset, t: Float) = Offset(
    start.x + (end.x - start.x) * t,
    start.y + (end.y - start.y) * t
)
