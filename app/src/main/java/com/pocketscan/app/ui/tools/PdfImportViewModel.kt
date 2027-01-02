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
import com.pocketscan.app.scan.PdfUnlocker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pulls pages out of an existing PDF into a scan.
 *
 * Android's own [PdfRenderer] does the work — no network, no extra library for ordinary files.
 * Pages are rendered at ~2× their point size (capped), which is what a 150 dpi scan looks like.
 *
 * A **password-protected** PDF is the interesting case: `PdfRenderer` cannot be told a password,
 * so [PdfUnlocker] first asks pdfbox (already in the app for "Protect PDF with a password") for a
 * decrypted copy, and that copy is what gets rendered. A wrong password is a message, not a dead
 * end — the picker stays open and the prompt comes back.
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
        val error: String? = null,
        /** True when the file is encrypted and the password prompt should be shown. */
        val needsPassword: Boolean = false,
        /** A password was tried and rejected — the prompt stays, with the reason on it. */
        val passwordWrong: Boolean = false
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** The file being imported, kept so a second attempt with a password does not need re-picking. */
    private var pendingUri: Uri? = null

    fun open(uri: Uri, fileName: String?) {
        if (_state.value.loading) return
        pendingUri = uri
        PdfUnlocker.clearCache(context)
        _state.update {
            it.copy(
                loading = true,
                error = null,
                pages = emptyList(),
                selected = emptySet(),
                needsPassword = false,
                passwordWrong = false,
                fileName = fileName ?: "PDF"
            )
        }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) { PdfUnlocker.prepare(context, uri, null) }
            handle(outcome, prompted = false)
        }
    }

    /** The password the user typed for an encrypted file. */
    fun submitPassword(password: String) {
        val uri = pendingUri ?: return
        if (_state.value.loading) return
        _state.update { it.copy(loading = true, error = null, passwordWrong = false) }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                PdfUnlocker.prepare(context, uri, password)
            }
            handle(outcome, prompted = true)
        }
    }

    /** Closing the password prompt leaves the picker usable instead of half-open. */
    fun dismissPassword() {
        _state.update { it.copy(needsPassword = false, passwordWrong = false) }
    }

    private suspend fun handle(outcome: PdfUnlocker.Outcome, prompted: Boolean) {
        when (outcome) {
            is PdfUnlocker.Outcome.Opened -> {
                val pages = withContext(Dispatchers.IO) { render(outcome.file) }
                if (pages == null) {
                    _state.update {
                        it.copy(
                            loading = false,
                            needsPassword = false,
                            error = "That PDF could not be read. It may be damaged."
                        )
                    }
                    return
                }
                _state.update {
                    it.copy(
                        loading = false,
                        needsPassword = false,
                        passwordWrong = false,
                        pages = pages,
                        selected = pages.map { page -> page.index }.toSet()
                    )
                }
            }

            PdfUnlocker.Outcome.NeedsPassword -> _state.update {
                it.copy(loading = false, needsPassword = true, passwordWrong = false)
            }

            PdfUnlocker.Outcome.WrongPassword -> _state.update {
                it.copy(
                    loading = false,
                    needsPassword = true,
                    passwordWrong = true,
                    error = if (prompted) null else it.error
                )
            }

            PdfUnlocker.Outcome.Unreadable -> _state.update {
                it.copy(
                    loading = false,
                    needsPassword = false,
                    error = "That PDF could not be opened. It may be damaged, or not a PDF at all."
                )
            }
        }
    }

    private fun render(file: File): List<RenderedPage>? = runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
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

    override fun onCleared() {
        super.onCleared()
        // The decrypted copy is a temporary secret: it goes the moment the screen does.
        PdfUnlocker.clearCache(context)
    }

    companion object {
        private const val MAX_PAGES = 60
        private const val MAX_RENDER_WIDTH = 1700
    }
}
