package com.pocketscan.app.ui.tools

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.data.DocumentRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pulls pages out of an existing PDF into a scan.
 *
 * Android's own [PdfRenderer] does the work — no extra library, no network. Pages are rendered
 * at ~2× their point size (capped), which is what a 150 dpi scan looks like.
 */
class PdfImportViewModel(
    private val repository: DocumentRepository,
    private val context: Context
) : ViewModel() {

    data class RenderedPage(val index: Int, val bitmap: Bitmap)

    data class UiState(
        val loading: Boolean = false,
        val pages: List<RenderedPage> = emptyList(),
        val selected: Set<Int> = emptySet(),
        val fileName: String = "",
        val busy: Boolean = false,
        val error: String? = null
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    fun open(uri: Uri, fileName: String?) {
        if (_state.value.loading) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    loading = true,
                    error = null,
                    pages = emptyList(),
                    selected = emptySet(),
                    fileName = fileName ?: "PDF"
                )
            }
            val result = withContext(Dispatchers.IO) { render(uri) }
            if (result == null) {
                _state.update {
                    it.copy(
                        loading = false,
                        error = "That PDF could not be opened. It may be password protected or damaged."
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(
                    loading = false,
                    pages = result,
                    selected = result.map { page -> page.index }.toSet()
                )
            }
        }
    }

    private fun render(uri: Uri): List<RenderedPage>? = runCatching {
        val descriptor: ParcelFileDescriptor =
            context.contentResolver.openFileDescriptor(uri, "r") ?: return null
        descriptor.use { pfd ->
            val renderer = PdfRenderer(pfd)
            try {
                val pages = ArrayList<RenderedPage>()
                val count = min(renderer.pageCount, MAX_PAGES)
                for (index in 0 until count) {
                    val page = renderer.openPage(index)
                    try {
                        val scale = min(
                            MAX_RENDER_WIDTH.toFloat() / page.width,
                            3f
                        ).coerceAtLeast(1f)
                        val width = (page.width * scale).roundToInt().coerceAtLeast(1)
                        val height = (page.height * scale).roundToInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        pages.add(RenderedPage(index, bitmap))
                    } finally {
                        page.close()
                    }
                }
                pages
            } finally {
                renderer.close()
            }
        }
    }.getOrNull()

    fun toggle(index: Int) {
        _state.update { current ->
            val selected = current.selected.toMutableSet()
            if (!selected.remove(index)) selected.add(index)
            current.copy(selected = selected)
        }
    }

    fun import(name: String, onDone: (documentId: String, firstPageId: String?) -> Unit) {
        val current = _state.value
        if (current.busy) return
        val chosen = current.pages.filter { current.selected.contains(it.index) }
        if (chosen.isEmpty()) {
            _state.update { it.copy(error = "Pick at least one page") }
            return
        }

        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            val created = withContext(Dispatchers.IO) {
                repository.createDocumentWithPages(
                    name = name.takeIf { it.isNotBlank() },
                    bitmaps = chosen.map { it.bitmap }
                )
            }
            _state.update { it.copy(busy = false) }
            onDone(created.documentId, created.firstPageId)
        }
    }

    companion object {
        private const val MAX_PAGES = 60
        private const val MAX_RENDER_WIDTH = 1700
    }
}
