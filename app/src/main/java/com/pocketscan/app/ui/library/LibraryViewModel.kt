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
import com.pocketscan.app.util.ShareUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    /** Searchable PDF straight from the library list. */
    fun sharePdf(document: DocumentEntity) {
        viewModelScope.launch {
            _uiState.value = UiState(busy = true, status = "Preparing pages…")
            try {
                val file = repository.exportSearchablePdf(document.id, ocrEngine) { progress ->
                    _uiState.value = UiState(busy = true, status = progress.label)
                }
                _uiState.value = when {
                    file == null -> UiState(message = "Nothing to export")
                    ShareUtils.shareFile(context, file, "application/pdf", "Share searchable PDF") ->
                        UiState()
                    else -> UiState(message = "The PDF was built, but no app could open the share sheet")
                }
            } catch (t: Throwable) {
                // Never let a failed export close the app.
                _uiState.value = UiState(
                    message = "Couldn't build the PDF: " +
                        (t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName)
                )
            }
        }
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }
}
