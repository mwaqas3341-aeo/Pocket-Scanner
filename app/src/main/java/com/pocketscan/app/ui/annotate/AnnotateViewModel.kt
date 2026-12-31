package com.pocketscan.app.ui.annotate

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.scan.AnnotationOp
import com.pocketscan.app.scan.PageAnnotator
import com.pocketscan.app.scan.ShapeKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Which brush the page editor is holding. */
enum class AnnotateTool(val label: String) {
    TEXT("Text"),
    SHAPES("Marks"),
    ERASE("Erase"),
    WATERMARK("Watermark")
}

/**
 * The page editor behind Add text / Erase / Watermark / Remove watermark.
 *
 * Everything the user does becomes an [AnnotationOp]; the picture is always re-rendered from
 * the untouched page plus the op list. That is what makes undo cheap and keeps the original
 * capture on disk — saving only replaces the *processed* image.
 */
class AnnotateViewModel(
    private val repository: DocumentRepository,
    private val pageId: String,
    /**
     * Scope for writing the finished page.
     *
     * The screen saves automatically when the user leaves, and [viewModelScope] is cancelled
     * as the screen is popped — a save on it can be killed halfway. Writing on the app scope
     * means "add text, then immediately go back" still lands.
     */
    private val workScope: CoroutineScope? = null
) : ViewModel() {

    private val saveScope: CoroutineScope get() = workScope ?: viewModelScope

    data class UiState(
        val loading: Boolean = true,
        val preview: Bitmap? = null,
        val tool: AnnotateTool = AnnotateTool.TEXT,
        val opacity: Float = 0.35f,
        val tiled: Boolean = true,
        /** Which mark the Marks tool is holding, and in what colour and thickness. */
        val shape: ShapeKind = ShapeKind.HIGHLIGHT,
        val shapeColor: Int = 0xCCFFEB3B.toInt(),
        val shapeThickness: Float = 0.008f,
        val error: String? = null,
        val busy: Boolean = false,
        val saved: Boolean = false,
        val canUndo: Boolean = false,
        val canRedo: Boolean = false
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var base: Bitmap? = null
    private val ops = ArrayList<AnnotationOp>()
    private val undone = ArrayList<AnnotationOp>()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val page = withContext(Dispatchers.IO) { repository.getPage(pageId) }
            if (page == null) {
                _state.update { it.copy(loading = false, error = "That page no longer exists") }
                return@launch
            }
            val bitmap = withContext(Dispatchers.IO) {
                repository.loadPageBitmap(page, maxDimension = MAX_EDIT_DIMENSION)
            }
            if (bitmap == null) {
                _state.update { it.copy(loading = false, error = "The page image could not be opened") }
                return@launch
            }
            base = bitmap
            ops.clear()
            undone.clear()
            rerender()
        }
    }

    fun setTool(tool: AnnotateTool) = _state.update { it.copy(tool = tool) }

    fun setOpacity(value: Float) = _state.update { it.copy(opacity = value.coerceIn(0.08f, 1f)) }

    fun setTiled(tiled: Boolean) = _state.update { it.copy(tiled = tiled) }

    fun setShape(kind: ShapeKind) = _state.update { it.copy(shape = kind) }

    fun setShapeColor(color: Int) = _state.update { it.copy(shapeColor = color) }

    fun setShapeThickness(value: Float) =
        _state.update { it.copy(shapeThickness = value.coerceIn(0.002f, 0.04f)) }

    /** One finished drag: a highlighter swipe, an arrow, a box or a circle. */
    fun addShape(startX: Float, startY: Float, endX: Float, endY: Float) {
        val current = _state.value
        // A tap (no drag) would otherwise leave an invisible zero-length mark.
        if (kotlin.math.abs(endX - startX) < 0.004f && kotlin.math.abs(endY - startY) < 0.004f) return
        push(
            AnnotationOp.Shape(
                kind = current.shape,
                startX = startX.coerceIn(0f, 1f),
                startY = startY.coerceIn(0f, 1f),
                endX = endX.coerceIn(0f, 1f),
                endY = endY.coerceIn(0f, 1f),
                color = current.shapeColor,
                thicknessFraction = current.shapeThickness
            )
        )
    }

    fun addText(
        text: String,
        nx: Float,
        ny: Float,
        sizeFraction: Float,
        color: Int,
        family: String,
        bold: Boolean,
        italic: Boolean
    ) {
        if (text.isBlank()) return
        push(
            AnnotationOp.Text(
                id = UUID.randomUUID().toString(),
                text = text,
                nx = nx.coerceIn(0f, 1f),
                ny = ny.coerceIn(0f, 1f),
                sizeFraction = sizeFraction,
                color = color,
                family = family,
                bold = bold,
                italic = italic
            )
        )
    }

    fun addWatermark(text: String, color: Int, sizeFraction: Float = 0.09f) {
        if (text.isBlank()) return
        push(
            AnnotationOp.Watermark(
                text = text,
                color = color,
                alpha = (_state.value.opacity * 255).toInt(),
                sizeFraction = sizeFraction,
                tiled = _state.value.tiled
            )
        )
    }

    /** One finished brush stroke. [points] are normalised page coordinates. */
    fun eraseStroke(points: List<Pair<Float, Float>>, radiusFraction: Float, thorough: Boolean) {
        if (points.isEmpty()) return
        push(AnnotationOp.Erase(points = points, radiusFraction = radiusFraction, thorough = thorough))
    }

    /** Fat, forgiving brush used by "Remove watermark". */
    fun removeWatermarkStroke(points: List<Pair<Float, Float>>) {
        eraseStroke(points, radiusFraction = 0.035f, thorough = true)
    }

    private fun push(op: AnnotationOp) {
        ops.add(op)
        undone.clear()
        rerender()
    }

    fun undo() {
        if (ops.isEmpty()) return
        undone.add(ops.removeAt(ops.size - 1))
        rerender()
    }

    fun redo() {
        if (undone.isEmpty()) return
        ops.add(undone.removeAt(undone.size - 1))
        rerender()
    }

    fun clearError() = _state.update { it.copy(error = null) }

    private fun rerender() {
        val source = base ?: return
        val snapshot = ops.toList()
        _state.update {
            it.copy(
                loading = it.loading && snapshot.isEmpty(),
                canUndo = snapshot.isNotEmpty(),
                canRedo = undone.isNotEmpty()
            )
        }
        viewModelScope.launch {
            val rendered = withContext(Dispatchers.Default) {
                PageAnnotator.render(source, snapshot)
            }
            _state.update { it.copy(loading = false, preview = rendered) }
        }
    }

    /** Writes the edited page over the page's processed image. */
    fun save(onSaved: () -> Unit) {
        val current = _state.value.preview ?: return
        if (_state.value.busy) return
        saveScope.launch {
            _state.update { it.copy(busy = true) }
            val path = withContext(Dispatchers.Default) {
                repository.replaceProcessed(pageId, current)
            }
            _state.update {
                it.copy(
                    busy = false,
                    saved = path != null,
                    error = if (path == null) "The page could not be saved" else null
                )
            }
            if (path != null) onSaved()
        }
    }

    companion object {
        /**
         * Editing happens at a capped resolution: a 3000 px scan copied for every render would
         * cost ~40 MB a pop. 2200 px still prints at 300 dpi on A4.
         */
        const val MAX_EDIT_DIMENSION = 2200

        /** The families offered in the font picker. Unknown names fall back to sans. */
        val FONTS = listOf(
            "sans-serif",
            "sans-serif-condensed",
            "sans-serif-medium",
            "sans-serif-black",
            "sans-serif-smallcaps",
            "serif",
            "serif-monospace",
            "monospace",
            "cursive",
            "casual",
            "dancing-script",
            "coming-soon",
            "noto-serif",
            "sans-serif-light"
        )

        fun fontLabel(family: String): String =
            family.replace('-', ' ').split(' ')
                .joinToString(" ") { word ->
                    word.replaceFirstChar { it.uppercase() }
                }
    }
}
