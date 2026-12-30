package com.pocketscan.app.ui.crop

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.scan.DocumentProcessor
import com.pocketscan.app.scan.NormQuad
import com.pocketscan.app.scan.QuadDetector
import com.pocketscan.app.scan.ScanFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class EditorMode { CROP, FILTER }

class CropFilterViewModel(
    private val repository: DocumentRepository,
    private val processor: DocumentProcessor,
    private val pageId: String,
    initialFilterId: String? = null
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val mode: EditorMode = EditorMode.CROP,
        val originalPreview: Bitmap? = null,
        val processedPreview: Bitmap? = null,
        val quad: NormQuad = NormQuad.FULL,
        val filter: ScanFilter = ScanFilter.ORIGINAL,
        val rotation: Int = 0,
        val saving: Boolean = false,
        val autoDetected: Boolean = false,
        val error: String? = null
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var previewSource: Bitmap? = null
    private var previewJob: Job? = null

    init {
        load(initialFilterId)
    }

    private fun load(initialFilterId: String?) {
        viewModelScope.launch {
            val page = repository.getPage(pageId)
            if (page == null) {
                _state.update { it.copy(loading = false, error = "This page no longer exists") }
                return@launch
            }

            val bitmap = repository.loadPageBitmap(page, PREVIEW_SOURCE_DIM)
            if (bitmap == null) {
                _state.update { it.copy(loading = false, error = "The page image is missing") }
                return@launch
            }

            previewSource = bitmap
            val savedQuad = NormQuad.decode(page.quad)
            val filter = initialFilterId?.let { ScanFilter.fromId(it) }
                ?: ScanFilter.fromId(page.filter)

            _state.update {
                it.copy(
                    loading = false,
                    originalPreview = bitmap,
                    quad = savedQuad ?: NormQuad.FULL,
                    filter = filter
                )
            }

            if (savedQuad == null && page.processedPath == null) {
                autoDetect()
            }
            rebuildPreview(force = true)
        }
    }

    private fun autoDetect() {
        val source = previewSource ?: return
        viewModelScope.launch {
            val detected = withContext(Dispatchers.Default) { QuadDetector.detect(source) }
            if (!detected.isFull()) {
                _state.update { it.copy(quad = detected, autoDetected = true) }
            }
        }
    }

    fun setMode(mode: EditorMode) {
        _state.update { it.copy(mode = mode) }
        if (mode == EditorMode.FILTER) rebuildPreview(force = true)
    }

    fun onQuadChange(quad: NormQuad) {
        _state.update { it.copy(quad = quad, autoDetected = false) }
    }

    fun resetQuad() {
        _state.update { it.copy(quad = NormQuad.FULL, autoDetected = false) }
    }

    fun onFilterChange(filter: ScanFilter) {
        _state.update { it.copy(filter = filter) }
        rebuildPreview()
    }

    fun rotateClockwise() {
        val source = previewSource ?: return
        viewModelScope.launch {
            val rotated = withContext(Dispatchers.Default) { processor.rotate(source, 90) }
            previewSource = rotated
            _state.update {
                it.copy(
                    originalPreview = rotated,
                    rotation = (it.rotation + 90) % 360,
                    quad = NormQuad.FULL,
                    autoDetected = false
                )
            }
            rebuildPreview(force = true)
        }
    }

    private fun rebuildPreview(force: Boolean = false) {
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            if (!force) delay(120)
            val snapshot = _state.value
            val source = previewSource ?: return@launch
            val processed = withContext(Dispatchers.Default) {
                processor.process(source, snapshot.quad, snapshot.filter, PREVIEW_OUTPUT_DIM)
            }
            _state.update { it.copy(processedPreview = processed) }
        }
    }

    fun save(onSaved: () -> Unit) {
        if (_state.value.saving) return
        viewModelScope.launch {
            _state.update { it.copy(saving = true) }
            try {
                val snapshot = _state.value
                repository.applyEdit(
                    pageId = pageId,
                    quad = snapshot.quad,
                    filter = snapshot.filter,
                    rotationDegrees = snapshot.rotation
                )
                _state.update { it.copy(saving = false) }
                onSaved()
            } catch (t: Throwable) {
                _state.update { it.copy(saving = false, error = t.message ?: "Could not save") }
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    private companion object {
        const val PREVIEW_SOURCE_DIM = 1600
        const val PREVIEW_OUTPUT_DIM = 1400
    }
}
