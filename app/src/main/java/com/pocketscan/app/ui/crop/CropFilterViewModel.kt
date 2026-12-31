package com.pocketscan.app.ui.crop

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.logo.AutoLogo
import com.pocketscan.app.ocr.OcrEngine
import kotlinx.coroutines.CoroutineScope
import com.pocketscan.app.scan.Adjustments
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

/**
 * One screen for both jobs: the page with its border
 * handles stays on screen while the filter strip sits underneath, so a preset can be judged
 * against the crop you are dragging and vice versa.
 *
 * Two different renders are involved and keeping them straight matters:
 *
 *  * [UiState.filteredPreview] — the *whole* photograph with the filter and adjustments
 *    applied, no perspective warp. This is what you look at while dragging corners,
 *    because you need to see everything outside them too.
 *  * the saved page — warp first, then filter, then adjustments, so the desk around the
 *    sheet can never influence the result.
 */
class CropFilterViewModel(
    private val repository: DocumentRepository,
    private val processor: DocumentProcessor,
    private val pageId: String,
    initialFilterId: String? = null,
    private val documentId: String? = null,
    /**
     * True when this page came from a fresh capture/import: saving then advances to the
     * next uncropped page. False when re-editing an old page from the document grid, where
     * jumping to some unrelated uncropped page would be baffling.
     */
    private val chainNextPage: Boolean = false,
    /** When the user turned on automatic logos, every finished page gets it here. */
    private val autoLogo: AutoLogo? = null,
    /** App-wide scope + engine, used to recognise the page's text after it is saved. */
    private val backgroundScope: CoroutineScope? = null,
    private val ocrEngine: OcrEngine? = null
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val originalPreview: Bitmap? = null,
        val filteredPreview: Bitmap? = null,
        val quad: NormQuad = NormQuad.FULL,
        val filter: ScanFilter = ScanFilter.MAGIC_COLOR,
        val adjustments: Adjustments = Adjustments.NONE,
        /** One small filtered preview per preset, for the filter strip. */
        val filterPreviews: Map<ScanFilter, Bitmap> = emptyMap(),
        val rotation: Int = 0,
        val saving: Boolean = false,
        val autoDetected: Boolean = false,
        val error: String? = null
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var previewSource: Bitmap? = null
    private var previewJob: Job? = null
    private var thumbsJob: Job? = null
    private var position: Int = 0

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
            position = page.position
            val savedQuad = NormQuad.decode(page.quad)
            val filter = initialFilterId?.let { ScanFilter.fromId(it) }
                ?: ScanFilter.fromId(page.filter)

            _state.update {
                it.copy(
                    loading = false,
                    originalPreview = bitmap,
                    quad = savedQuad ?: NormQuad.FULL,
                    filter = filter,
                    adjustments = Adjustments(page.brightness, page.contrast, page.detail)
                )
            }

            if (savedQuad == null && page.processedPath == null) {
                autoDetect()
            }
            rebuildPreview(force = true)
            rebuildFilterPreviews()
        }
    }

    private fun autoDetect() {
        val source = previewSource ?: return
        viewModelScope.launch {
            val detected = withContext(Dispatchers.Default) { QuadDetector.detect(source) }
            if (!detected.isFull()) {
                _state.update { it.copy(quad = detected, autoDetected = true) }
                rebuildFilterPreviews()
            }
        }
    }

    fun onQuadChange(quad: NormQuad) {
        _state.update { it.copy(quad = quad, autoDetected = false) }
        rebuildFilterPreviews()
    }

    fun resetQuad() {
        _state.update { it.copy(quad = NormQuad.FULL, autoDetected = false) }
        rebuildFilterPreviews()
    }

    fun onFilterChange(filter: ScanFilter) {
        _state.update { it.copy(filter = filter) }
        rebuildPreview()
        rebuildFilterPreviews()
    }

    /** Equaliser slider moved. Debounced through [rebuildPreview] like a crop drag. */
    fun onBrightnessChange(value: Int) {
        _state.update { it.copy(adjustments = it.adjustments.copy(brightness = value.coerceIn(-100, 100))) }
        rebuildPreview()
        rebuildFilterPreviews()
    }

    fun onContrastChange(value: Int) {
        _state.update { it.copy(adjustments = it.adjustments.copy(contrast = value.coerceIn(-100, 100))) }
        rebuildPreview()
        rebuildFilterPreviews()
    }

    fun onDetailChange(value: Int) {
        _state.update { it.copy(adjustments = it.adjustments.copy(detail = value.coerceIn(0, 100))) }
        rebuildPreview()
        rebuildFilterPreviews()
    }

    fun resetAdjustments() {
        _state.update { it.copy(adjustments = Adjustments.NONE) }
        rebuildPreview()
        rebuildFilterPreviews()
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
            rebuildFilterPreviews()
            autoDetect()
        }
    }

    /**
     * Builds the little "what does this look like" thumbnails for the filter strip.
     *
     * They are warped first, so every swatch shows the *cropped page only* — the
     * table/desk around the sheet never influences a preview, and the same filter code
     * path produces the saved page at full resolution.
     */
    private fun rebuildFilterPreviews() {
        thumbsJob?.cancel()
        thumbsJob = viewModelScope.launch {
            delay(140) // let a corner drag settle before re-rendering 7 swatches
            val snapshot = _state.value
            val source = previewSource ?: return@launch
            val previews = withContext(Dispatchers.Default) {
                val cropped = if (snapshot.quad.isFull()) {
                    processor.preview(source, FILTER_THUMB_DIM)
                } else {
                    processor.warp(source, snapshot.quad, FILTER_THUMB_DIM)
                }
                ScanFilter.entries.associateWith {
                    processor.applyAdjustments(processor.applyFilter(cropped, it), snapshot.adjustments)
                }
            }
            _state.update { it.copy(filterPreviews = previews) }
        }
    }

    /**
     * Re-renders the big preview: the whole photo with the current look applied, so the
     * filter and the crop can be judged together.
     */
    private fun rebuildPreview(force: Boolean = false) {
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            if (!force) delay(90)
            val snapshot = _state.value
            val source = previewSource ?: return@launch
            val rendered = withContext(Dispatchers.Default) {
                processor.process(
                    src = source,
                    quad = NormQuad.FULL, // no warp: the corners are still being placed
                    filter = snapshot.filter,
                    maxDimension = PREVIEW_OUTPUT_DIM,
                    adjustments = snapshot.adjustments
                )
            }
            _state.update { it.copy(filteredPreview = rendered) }
        }
    }

    /**
     * Saves the page and reports which page to edit next, if any: after a multi-shot capture
     * this walks the user through every new page instead of dropping them on the grid.
     */
    fun save(onSaved: (nextPageId: String?) -> Unit) {
        if (_state.value.saving) return
        viewModelScope.launch {
            _state.update { it.copy(saving = true) }
            try {
                val snapshot = _state.value
                repository.applyEdit(
                    pageId = pageId,
                    quad = snapshot.quad,
                    filter = snapshot.filter,
                    rotationDegrees = snapshot.rotation,
                    adjustments = snapshot.adjustments
                )
                // The page image is final now; an automatic logo goes on before anyone sees it.
                // Failures are swallowed on purpose — scanning must never stop for a logo.
                runCatching { autoLogo?.applyToPage(pageId) }

                // Recognise the text now, in the background, so sharing a searchable PDF later
                // does not have to wait for the OCR of every page.
                if (backgroundScope != null && ocrEngine != null) {
                    backgroundScope.launch {
                        runCatching { repository.prefetchOcr(pageId, ocrEngine) }
                    }
                }

                val next = if (chainNextPage) {
                    documentId?.let { repository.nextUneditedPageId(it, position) }
                } else {
                    null
                }
                _state.update { it.copy(saving = false) }
                onSaved(next)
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
        const val FILTER_THUMB_DIM = 300
    }
}
