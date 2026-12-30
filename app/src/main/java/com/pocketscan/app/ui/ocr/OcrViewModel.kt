package com.pocketscan.app.ui.ocr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.ocr.OcrEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

class OcrViewModel(
    private val repository: DocumentRepository,
    private val engine: OcrEngine,
    private val documentId: String
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val status: String = "Preparing…",
        val text: String = "",
        val error: String? = null,
        val engineName: String = ""
    )

    private val _state = MutableStateFlow(UiState(engineName = engine.displayName))
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        recognize(force = false)
    }

    /** Re-runs recognition for every page, ignoring the cache. */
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

            _state.value = UiState(
                loading = false,
                status = "",
                text = text,
                error = if (text.isBlank()) {
                    "No readable text found. Try a sharper, well-lit capture or the B&W filter."
                } else {
                    null
                },
                engineName = engine.displayName
            )
        }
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
}
