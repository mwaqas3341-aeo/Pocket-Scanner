package com.pocketscan.app.ui.library

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.ocr.OcrEngine
import com.pocketscan.app.data.db.DocumentEntity
import com.pocketscan.app.data.db.PageMatch
import com.pocketscan.app.util.ImageUtils
import com.pocketscan.app.scan.ShareQuality
import com.pocketscan.app.util.GallerySaver
import com.pocketscan.app.util.ShareUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val repository: DocumentRepository,
    private val context: Context,
    private val ocrEngine: OcrEngine
) : ViewModel() {

    data class UiState(
        val busy: Boolean = false,
        val status: String? = null,
        val message: String? = null
    )

    private val query = MutableStateFlow("")

    val documents: StateFlow<List<DocumentEntity>> = query
        .debounce { if (it.isBlank()) 0L else 250L }
        .flatMapLatest { repository.documents(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Individual page hits, so a search can point at the exact JPG. */
    val pageMatches: StateFlow<List<PageMatch>> = query
        .debounce { if (it.isBlank()) 0L else 250L }
        .flatMapLatest { value ->
            if (value.isBlank()) flowOf(emptyList()) else repository.pageMatches(value)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _searchActive = MutableStateFlow(false)
    val searchActive: StateFlow<Boolean> = _searchActive.asStateFlow()

    fun setSearchActive(active: Boolean) {
        _searchActive.value = active
        if (!active) query.value = ""
    }

    fun onQueryChange(value: String) {
        query.value = value
    }

    fun importImages(uris: List<Uri>, onCreated: (documentId: String, firstPageId: String?) -> Unit) {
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
            val created = repository.createDocumentWithPages(null, bitmaps)
            _uiState.value = UiState()
            onCreated(created.documentId, created.firstPageId)
        }
    }

    fun rename(document: DocumentEntity, name: String) {
        viewModelScope.launch { repository.renameDocument(document.id, name) }
    }

    fun delete(document: DocumentEntity) {
        viewModelScope.launch { repository.deleteDocument(document.id) }
    }

    /**
     * Long-press selection in the list. Kept in the ViewModel so it survives rotation and
     * so the top and bottom bars can read the same source of truth.
     */
    private val _selection = MutableStateFlow<Set<String>>(emptySet())
    val selection: StateFlow<Set<String>> = _selection.asStateFlow()

    fun toggleSelection(documentId: String) {
        _selection.update { current ->
            if (current.contains(documentId)) current - documentId else current + documentId
        }
    }

    fun clearSelection() {
        _selection.value = emptySet()
    }

    fun selectAll(ids: List<String>) {
        _selection.value = ids.toSet()
    }

    fun deleteSelected() {
        val ids = _selection.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            _uiState.value = UiState(busy = true, status = "Deleting ${ids.size} scan(s)…")
            ids.forEach { repository.deleteDocument(it) }
            _selection.value = emptySet()
            _uiState.value = UiState(message = "Deleted ${ids.size} scan(s)")
        }
    }

    /** Searchable PDF straight from the library list. */
    fun sharePdf(document: DocumentEntity, quality: ShareQuality = ShareQuality.BEST) =
        shareDocuments(listOf(document.id), quality)

    /**
     * One PDF per selected scan, shared together through the system share sheet.
     *
     * Sharing several documents as *separate* PDFs keeps each scan a single document (and each
     * one's own name); the receiving app — Mail, Drive, Files — gets them as N attachments.
     */
    fun shareDocuments(ids: List<String>, quality: ShareQuality) {
        if (ids.isEmpty() || _uiState.value.busy) return
        viewModelScope.launch {
            _uiState.value = UiState(busy = true, status = "Preparing pages…")
            try {
                val files = ArrayList<java.io.File>(ids.size)
                ids.forEachIndexed { index, id ->
                    _uiState.value = UiState(
                        busy = true,
                        status = if (ids.size == 1) {
                            "Preparing pages…"
                        } else {
                            "Document ${index + 1} of ${ids.size}…"
                        }
                    )
                    val file = repository.exportSearchablePdf(id, ocrEngine, quality) { progress ->
                        _uiState.value = UiState(busy = true, status = progress.label)
                    }
                    if (file != null) files += file
                }
                if (files.isEmpty()) {
                    _uiState.value = UiState(message = "Nothing to share")
                    return@launch
                }

                val shared = ShareUtils.shareFiles(
                    context,
                    files,
                    "application/pdf",
                    if (files.size == 1) "Share searchable PDF" else "Share ${files.size} PDFs"
                )
                _selection.value = emptySet()
                _uiState.value = UiState(
                    message = if (shared) "" else "The PDFs were built, but no app could open the share sheet"
                )
            } catch (t: Throwable) {
                _uiState.value = UiState(
                    message = "Couldn't build the PDF: " +
                        (t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName)
                )
            }
        }
    }

    /** Copies the selected scans into the phone's gallery, one JPG per page. */
    fun saveDocumentsToGallery(ids: List<String>, quality: ShareQuality) {
        if (ids.isEmpty() || _uiState.value.busy) return
        viewModelScope.launch {
            _uiState.value = UiState(busy = true, status = "Preparing pages…")
            try {
                var saved = 0
                var total = 0
                ids.forEachIndexed { index, id ->
                    if (ids.size > 1) {
                        _uiState.value = UiState(
                            busy = true,
                            status = "Document ${index + 1} of ${ids.size}…"
                        )
                    }
                    val staged = repository.stageGalleryPages(id, quality, ocrEngine) { progress ->
                        _uiState.value = UiState(busy = true, status = progress.label)
                    }
                    total += staged.size
                    withContext(Dispatchers.IO) {
                        staged.forEach { page ->
                            if (GallerySaver.saveFile(context, page.file, page.displayName) != null) {
                                saved++
                            }
                        }
                    }
                }
                if (total == 0) {
                    _uiState.value = UiState(message = "Nothing to save")
                    return@launch
                }
                _selection.value = emptySet()
                _uiState.value = UiState(
                    message = "Saved $saved page(s) to Pictures/PocketScan"
                )
            } catch (t: Throwable) {
                _uiState.value = UiState(
                    message = "Couldn't save to the gallery: " +
                        (t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName)
                )
            }
        }
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }
}
