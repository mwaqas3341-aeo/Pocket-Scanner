package com.pocketscan.app.ui.capture

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.util.ImageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class CaptureViewModel(
    private val repository: DocumentRepository,
    private val context: Context,
    private val existingDocumentId: String?
) : ViewModel() {

    private val _captured = MutableStateFlow<List<String>>(emptyList())
    val captured: StateFlow<List<String>> = _captured.asStateFlow()

    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun addCapture(path: String) {
        _captured.value = _captured.value + path
    }

    fun removeCapture(path: String) {
        _captured.value = _captured.value - path
        runCatching { File(path).delete() }
    }

    fun clearError() {
        _error.value = null
    }

    /**
     * Decodes the captures and writes them into a document, then hands back the pages that
     * were just created so the caller can jump straight into the crop editor for the first
     * one (CamScanner goes camera → border adjustment with no stop in between).
     */
    fun finish(onDone: (documentId: String, firstPageId: String?) -> Unit) {
        val paths = _captured.value
        if (paths.isEmpty() || _saving.value) return

        viewModelScope.launch {
            _saving.value = true
            try {
                val bitmaps = withContext(Dispatchers.IO) {
                    paths.mapNotNull { path -> ImageUtils.loadFromFile(path) }
                }
                if (bitmaps.isEmpty()) {
                    _error.value = "The captures could not be read"
                    return@launch
                }

                val (documentId, firstPageId) = if (existingDocumentId == null) {
                    val created = repository.createDocumentWithPages(null, bitmaps)
                    created.documentId to created.firstPageId
                } else {
                    val pageIds = repository.addPages(existingDocumentId, bitmaps)
                    existingDocumentId to pageIds.firstOrNull()
                }

                withContext(Dispatchers.IO) {
                    paths.forEach { path -> runCatching { File(path).delete() } }
                }
                _captured.value = emptyList()
                onDone(documentId, firstPageId)
            } catch (t: Throwable) {
                _error.value = t.message ?: "Something went wrong while saving"
            } finally {
                _saving.value = false
            }
        }
    }
}
