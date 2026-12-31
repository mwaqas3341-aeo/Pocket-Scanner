package com.pocketscan.app.ui.ocr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.ocr.OcrEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/**
 * Extracted text, one editor per page.
 *
 * OCR is never perfect — a misread digit in an invoice total is the usual complaint — so the
 * text is editable, and an edit is written back into the page row (and therefore into the
 * document's searchable text, the library search, the PDF text layer and the .txt export).
 * Saving is debounced while typing, plus an explicit save for reassurance.
 */
class OcrViewModel(
    private val repository: DocumentRepository,
    private val engine: OcrEngine,
    private val documentId: String,
    /**
     * Scope for the *writes*.
     *
     * [viewModelScope] dies the moment the user leaves the screen, which is exactly when the
     * debounced autosave and the "save on back" are still in flight — so the last thing the
     * user typed could be cancelled on its way to the database. Writes therefore run on the
     * app-wide scope and land no matter where the user goes next.
     */
    private val backgroundScope: CoroutineScope? = null
) : ViewModel() {

    private val workScope: CoroutineScope get() = backgroundScope ?: viewModelScope

    data class UiState(
        val loading: Boolean = true,
        val status: String = "Preparing…",
        val pages: List<DocumentRepository.PageText> = emptyList(),
        /** Whole-document text, rebuilt from the pages as they are edited. */
        val text: String = "",
        val dirty: Boolean = false,
        val saving: Boolean = false,
        val error: String? = null,
        val engineName: String = ""
    )

    private val _state = MutableStateFlow(UiState(engineName = engine.displayName))
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** What is actually stored, so only real edits are written. */
    private val storedTexts = mutableMapOf<String, String>()
    private var saveJob: Job? = null

    init {
        recognize(force = false)
    }

    /** Re-runs recognition for every page, ignoring the cache (and any hand edits). */
    fun rerun() = recognize(force = true)

    private fun recognize(force: Boolean) {
        viewModelScope.launch {
            _state.value = UiState(
                loading = true,
                status = "Preparing…",
                engineName = engine.displayName
            )

            val pages = repository.userPages(documentId)
            if (pages.isEmpty()) {
                _state.value = UiState(
                    loading = false,
                    error = "This scan has no pages",
                    engineName = engine.displayName
                )
                return@launch
            }

            val text = repository.recognizeDocument(
                documentId = documentId,
                engine = engine,
                force = force
            ) { progress ->
                _state.update { it.copy(status = progress.label) }
            }

            val pageTexts = repository.pageTexts(documentId)
            storedTexts.clear()
            pageTexts.forEach { storedTexts[it.pageId] = it.text }

            _state.value = UiState(
                loading = false,
                status = "",
                pages = pageTexts,
                text = text.ifBlank { aggregate(pageTexts) },
                error = if (pageTexts.all { it.text.isBlank() }) {
                    "No readable text found. Try a sharper, well-lit capture or the B&W filter."
                } else {
                    null
                },
                engineName = engine.displayName
            )
        }
    }

    /** Called on every keystroke; the write itself is debounced. */
    fun onPageTextChange(pageId: String, value: String) {
        _state.update { current ->
            current.copy(
                pages = current.pages.map { if (it.pageId == pageId) it.copy(text = value) else it },
                text = aggregate(current.pages.map { if (it.pageId == pageId) it.copy(text = value) else it }),
                dirty = true
            )
        }

        saveJob?.cancel()
        saveJob = workScope.launch {
            delay(AUTOSAVE_DELAY_MS)
            persist()
        }
    }

    /** The toolbar "save" — flushes immediately. */
    fun saveNow(onSaved: (() -> Unit)? = null) {
        saveJob?.cancel()
        workScope.launch {
            persist()
            onSaved?.invoke()
        }
    }

    /**
     * Writes only the pages whose text actually changed. Unedited pages keep their OCR word
     * boxes, so the PDF text layer stays precisely positioned on them.
     */
    private suspend fun persist() {
        val snapshot = _state.value
        val changed = snapshot.pages.filter { it.text.trim() != storedTexts[it.pageId].orEmpty().trim() }
        if (changed.isEmpty()) {
            _state.update { it.copy(dirty = false) }
            return
        }

        _state.update { it.copy(saving = true) }
        for (page in changed) {
            repository.updatePageText(page.pageId, page.text)
            storedTexts[page.pageId] = page.text.trim()
        }
        _state.update {
            it.copy(
                saving = false,
                dirty = false,
                text = aggregate(it.pages),
                status = if (changed.size == 1) "Text saved" else "${changed.size} pages saved"
            )
        }
    }

    fun clearStatus() {
        _state.update { it.copy(status = "") }
    }

    fun saveAsTextFile(onReady: (File?) -> Unit) {
        val text = _state.value.text
        if (text.isBlank()) {
            onReady(null)
            return
        }
        viewModelScope.launch {
            onReady(repository.saveTextFile(documentId, text))
        }
    }

    /** Same shape the repository uses for the document row, so the two never disagree. */
    private fun aggregate(pages: List<DocumentRepository.PageText>): String {
        if (pages.isEmpty()) return ""
        if (pages.size == 1) return pages.first().text
        return pages.mapIndexed { index, page -> "--- Page ${index + 1} ---\n${page.text}" }
            .joinToString("\n\n")
    }

    private companion object {
        const val AUTOSAVE_DELAY_MS = 700L
    }
}
