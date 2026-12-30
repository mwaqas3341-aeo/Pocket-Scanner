package com.pocketscan.app.ui.document

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.data.db.DocumentEntity
import com.pocketscan.app.data.db.PageEntity
import com.pocketscan.app.ocr.OcrEngine
import com.pocketscan.app.util.ImageUtils
import com.pocketscan.app.util.ShareUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DocumentViewModel(
    private val repository: DocumentRepository,
    private val context: Context,
    private val ocrEngine: OcrEngine,
    private val documentId: String
) : ViewModel() {

    data class UiState(
        val busy: Boolean = false,
        val status: String? = null,
        val message: String? = null
    )

    val document: StateFlow<DocumentEntity?> = repository.document(documentId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val pages: StateFlow<List<PageEntity>> = repository.pages(documentId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    fun rename(name: String) {
        viewModelScope.launch { repository.renameDocument(documentId, name) }
    }

    fun deleteDocument(onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.deleteDocument(documentId)
            onDeleted()
        }
    }

    fun deletePage(pageId: String) {
        viewModelScope.launch { repository.deletePage(pageId) }
    }

    fun movePage(pageId: String, direction: Int) {
        viewModelScope.launch { repository.movePage(pageId, direction) }
    }

    /** Imports into this document and reports the first new page, so the caller can open it. */
    fun importPages(uris: List<Uri>, onImported: (firstPageId: String?) -> Unit = {}) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _uiState.value = UiState(busy = true, status = "Importing ${uris.size} image(s)…")
            val bitmaps = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri -> ImageUtils.loadFromUri(context, uri) }
            }
            if (bitmaps.isEmpty()) {
                _uiState.value = UiState(message = "Those images could not be opened")
                return@launch
            }
            val pageIds = repository.addPages(documentId, bitmaps)
            _uiState.value = UiState()
            onImported(pageIds.firstOrNull())
        }
    }

    /**
     * Builds a PDF with an invisible text layer, so every page stays searchable
     * (Ctrl+F, Acrobat, Drive preview, Spotlight).
     */
    fun exportSearchablePdf() {
        if (_uiState.value.busy) return
        viewModelScope.launch {
            _uiState.value = UiState(busy = true, status = "Preparing pages…")
            try {
                val file = repository.exportSearchablePdf(documentId, ocrEngine) { progress ->
                    _uiState.value = UiState(busy = true, status = progress.label)
                }
                _uiState.value = when {
                    file == null -> UiState(message = "Nothing to export yet")
                    ShareUtils.shareFile(context, file, "application/pdf", "Share searchable PDF") ->
                        UiState()
                    else -> UiState(message = "The PDF was built, but no app could open the share sheet")
                }
            } catch (t: Throwable) {
                // A failed export must never look like a crash: the OS would close the app.
                _uiState.value = UiState(message = "Couldn't build the PDF: ${t.friendly()}")
            }
        }
    }

    /**
     * Exports every page as a JPG with its OCR text embedded in the file metadata,
     * plus `.txt` sidecars, then opens the share sheet (Drive, Files, email…).
     */
    fun exportSearchableImages() {
        if (_uiState.value.busy) return
        viewModelScope.launch {
            _uiState.value = UiState(busy = true, status = "Preparing pages…")
            try {
                val export = repository.exportSearchableImages(documentId, ocrEngine) { progress ->
                    _uiState.value = UiState(busy = true, status = progress.label)
                }
                if (export == null || export.images.isEmpty()) {
                    _uiState.value = UiState(message = "Nothing to export yet")
                    return@launch
                }

                val shared = ShareUtils.shareFiles(
                    context,
                    export.images,
                    "image/jpeg",
                    "Save searchable pages to…"
                )
                _uiState.value = UiState(
                    message = if (shared) {
                        "Exported ${export.images.size} searchable JPG(s) · text saved as .txt"
                    } else {
                        "Exported ${export.images.size} JPG(s), but no app could open the share sheet"
                    }
                )
            } catch (t: Throwable) {
                _uiState.value = UiState(message = "Couldn't export the images: ${t.friendly()}")
            }
        }
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }

    /** Short, human-size explanation for the status bar — no stack traces in the UI. */
    private fun Throwable.friendly(): String =
        message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName
}
