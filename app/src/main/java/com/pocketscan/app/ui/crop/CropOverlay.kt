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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.pocketscan.app.scan.NormQuad
import kotlin.math.min
import kotlin.math.roundToInt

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
 * Handle ids, CamScanner-style: eight circles around the selection.
 *
 *  * `0..3` — the four corners, each moves on its own.
 *  * `4..7` — the midpoint of edge `id - 4` (top, right, bottom, left). Dragging one
 *    slides the whole edge, so you shrink or grow the selection without touching
 *    the corners one by one.
 */
private const val HANDLE_COUNT = 8
private const val EDGE_INDEX_OFFSET = 4

private fun List<Offset>.withEdgeMidpoints(): List<Offset> {
    val corners = this
    return corners + List(4) { edge ->
        val a = corners[edge]
        val b = corners[(edge + 1) % 4]
        Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
    }
}

/**
 * The crop editor's interactive layer: dimmed surroundings, rule-of-thirds guides,
 * eight draggable handles and (while dragging) a magnifier loupe.
 */
@Composable
fun CropOverlay(
    quad: NormQuad,
    onQuadChange: (NormQuad) -> Unit,
    modifier: Modifier = Modifier,
    /** The page being cropped — drawn inside the loupe so fine placement is possible. */
    image: ImageBitmap? = null
) {
    var canvasSize by remember { mutableStateOf(Size.Zero) }
    var activeHandle by remember { mutableStateOf(-1) }

    val currentQuad by rememberUpdatedState(quad)
    val currentOnChange by rememberUpdatedState(onQuadChange)

    Canvas(
        modifier = modifier
            .onSizeChanged { canvasSize = Size(it.width.toFloat(), it.height.toFloat()) }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { position ->
                        if (canvasSize.width <= 0f || canvasSize.height <= 0f) {
                            activeHandle = -1
                            return@detectDragGestures
                        }
                        val handles = currentQuad.toOffsets(canvasSize).withEdgeMidpoints()
                        var best = -1
                        var bestDistance = Float.MAX_VALUE
                        handles.forEachIndexed { index, point ->
                            val distance = (point - position).getDistance()
                            if (distance < bestDistance) {
                                bestDistance = distance
                                best = index
                            }
                        }
                        // Generous touch target: an 18 % radius around each handle.
                        val threshold = min(canvasSize.width, canvasSize.height) * 0.18f
                        activeHandle = if (bestDistance <= threshold) best else -1
                    },
                    onDragEnd = { activeHandle = -1 },
                    onDragCancel = { activeHandle = -1 }
                ) { change, dragAmount ->
                    change.consume()
                    val handle = activeHandle
                    if (handle < 0 || canvasSize.width <= 0f || canvasSize.height <= 0f) {
                        return@detectDragGestures
                    }

                    val points = currentQuad.toOffsets(canvasSize).toMutableList()

                    fun move(index: Int, delta: Offset) {
                        val moved = points[index] + delta
                        points[index] = Offset(
                            moved.x.coerceIn(0f, canvasSize.width),
                            moved.y.coerceIn(0f, canvasSize.height)
                        )
                    }

                    if (handle < EDGE_INDEX_OFFSET) {
                        // A single corner: it follows the finger exactly.
                        move(handle, dragAmount)
                    } else {
                        // An edge midpoint: both of its corners travel together, which
                        // is how you shorten a side or grow the selection.
                        val edge = handle - EDGE_INDEX_OFFSET
                        move(edge, dragAmount)
                        move((edge + 1) % 4, dragAmount)
                    }

                    currentOnChange(offsetsToQuad(points, canvasSize))
                }
            }
    ) {
        val size = Size(this.size.width, this.size.height)
        if (size.width <= 0f || size.height <= 0f) return@Canvas

        val corners = quad.toOffsets(size)
        val handles = corners.withEdgeMidpoints()

        val quadPath = Path().apply {
            moveTo(corners[0].x, corners[0].y)
            lineTo(corners[1].x, corners[1].y)
            lineTo(corners[2].x, corners[2].y)
            lineTo(corners[3].x, corners[3].y)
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
        val accent = Color(0xFF2563EB)
        drawPath(quadPath, Color.White, style = Stroke(width = 3f))
        for (i in 1..2) {
            val t = i / 3f
            drawLine(Color.White.copy(alpha = 0.35f), lerp(corners[0], corners[1], t), lerp(corners[3], corners[2], t), strokeWidth = 1.5f)
            drawLine(Color.White.copy(alpha = 0.35f), lerp(corners[0], corners[3], t), lerp(corners[1], corners[2], t), strokeWidth = 1.5f)
        }

        // Edge-midpoint handles (drawn first so corners sit on top).
        handles.forEachIndexed { index, point ->
            val isCorner = index < EDGE_INDEX_OFFSET
            if (isCorner) return@forEachIndexed
            val active = index == activeHandle
            drawCircle(Color.White.copy(alpha = 0.85f), radius = if (active) 15f else 11f, center = point)
            drawCircle(accent, radius = if (active) 9f else 6.5f, center = point)
        }

        // Corner handles.
        handles.forEachIndexed { index, point ->
            if (index >= EDGE_INDEX_OFFSET) return@forEachIndexed
            val active = index == activeHandle
            drawCircle(Color.White.copy(alpha = 0.25f), radius = if (active) 26f else 20f, center = point)
            drawCircle(Color.White, radius = if (active) 14f else 11f, center = point)
            drawCircle(accent, radius = if (active) 14f else 11f, center = point, style = Stroke(width = 3.5f))
        }

        if (activeHandle in 0 until HANDLE_COUNT) {
            drawMagnifier(image, size, handles[activeHandle])
        }
    }
}

/**
 * Loupe pinned to the corner of the preview opposite the handle you are dragging,
 * zoomed 3x with a crosshair on the exact pixel — the trick CamScanner uses to make
 * corner placement accurate.
 */
private fun DrawScope.drawMagnifier(image: ImageBitmap?, size: Size, focus: Offset) {
    if (image == null) return

    val radius = min(size.width, size.height) * 0.17f
    if (radius < 8f) return
    val margin = radius + 10f
    val center = Offset(
        x = if (focus.x < size.width / 2f) size.width - margin else margin,
        y = if (focus.y < size.height / 2f) size.height - margin else margin
    )

    val zoom = 3f
    val dstSize = IntSize((size.width * zoom).roundToInt(), (size.height * zoom).roundToInt())
    val dstOffset = IntOffset(
        (center.x - focus.x * zoom).roundToInt(),
        (center.y - focus.y * zoom).roundToInt()
    )

    val loupe = Path().apply { addOval(Rect(center = center, radius = radius)) }
    clipPath(loupe) {
        drawImage(
            image = image,
            dstOffset = dstOffset,
            dstSize = dstSize
        )
        drawRect(Color.Black.copy(alpha = 0.12f))
        // Crosshair on the point being placed.
        drawLine(Color.White.copy(alpha = 0.75f), Offset(center.x - radius, center.y), Offset(center.x + radius, center.y), strokeWidth = 1.5f)
        drawLine(Color.White.copy(alpha = 0.75f), Offset(center.x, center.y - radius), Offset(center.x, center.y + radius), strokeWidth = 1.5f)
    }
    drawPath(loupe, Color.White, style = Stroke(width = 3f))
    drawCircle(Color(0xFF2563EB), radius = 4f, center = center)
}

private fun lerp(start: Offset, end: Offset, t: Float) = Offset(
    start.x + (end.x - start.x) * t,
    start.y + (end.y - start.y) * t
)
